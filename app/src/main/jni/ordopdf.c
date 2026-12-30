/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
// The only door to PDFium. Loaded in the isolated :pdf process alone, called from one thread, never trusted by the app.
#define _GNU_SOURCE
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#include "fpdf_doc.h"
#include "fpdf_formfill.h"
#include "fpdf_text.h"
#include "fpdfview.h"

#define PDF(name) Java_me_zhanghai_android_files_viewer_pdf_PdfiumNative_##name

typedef struct {
    FPDF_FILEACCESS access;
    FPDF_FORMFILLINFO info;
    int fd;
    FPDF_DOCUMENT document;
    FPDF_FORMHANDLE form;
    FPDF_PAGE page;
} Doc;

static Doc *doc(jlong handle) { return (Doc *) (intptr_t) handle; }

static int readBlock(void *user, unsigned long position, unsigned char *buffer, unsigned long size) {
    const int fd = ((Doc *) user)->fd;
    while (size > 0) {
        const ssize_t n = pread64(fd, buffer, size, (off64_t) position);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return 0;
        buffer += n;
        position += n;
        size -= n;
    }
    return 1;
}

static void closePage(Doc *d) {
    if (!d->page) return;
    if (d->form) FORM_OnBeforeClosePage(d->page, d->form);
    FPDF_ClosePage(d->page);
    d->page = NULL;
}

// At least one point, and nothing a cast could not hold (NaN becomes 1).
static jlong points(float length) { return lroundf(fminf(fmaxf(length, 1), 1e6f)); }

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) vm;
    (void) reserved;
    const FPDF_LIBRARY_CONFIG config = {.version = 2};
    FPDF_InitLibraryWithConfig(&config);
    return JNI_VERSION_1_6;
}

// 0 when the file is damaged, -1 when it needs another password. The caller keeps the descriptor open until close().
JNIEXPORT jlong JNICALL PDF(open)(JNIEnv *env, jobject self, jint fd, jbyteArray password) {
    struct stat status;
    // PDFium counts in unsigned long, 32 bits on 32-bit devices.
    if (fstat(fd, &status) || status.st_size <= 0 || (unsigned long long) status.st_size > ULONG_MAX) return 0;
    Doc *d = calloc(1, sizeof(Doc));
    if (!d) return 0;
    d->fd = fd;
    d->access.m_FileLen = (unsigned long) status.st_size;
    d->access.m_GetBlock = readBlock;
    d->access.m_Param = d;
    char *secret = NULL;
    if (password) {
        const jsize length = (*env)->GetArrayLength(env, password);
        secret = calloc(1, (size_t) length + 1);
        if (secret) (*env)->GetByteArrayRegion(env, password, 0, length, (jbyte *) secret);
    }
    d->document = FPDF_LoadCustomDocument(&d->access, secret);
    free(secret);
    if (!d->document) {
        free(d);
        return FPDF_GetLastError() == FPDF_ERR_PASSWORD ? -1 : 0;
    }
    // Only to draw what fields hold. No callbacks: a document cannot reach anything outside.
    d->info.version = 1;
    d->form = FPDFDOC_InitFormFillEnvironment(d->document, &d->info);
    return (jlong) (intptr_t) d;
}

JNIEXPORT jint JNICALL PDF(pageCount)(JNIEnv *env, jobject self, jlong handle) {
    return FPDF_GetPageCount(doc(handle)->document);
}

// Width << 32 | height in points as shown, rotation included; 0 when the page cannot be read.
// The page stays open for draw().
JNIEXPORT jlong JNICALL PDF(openPage)(JNIEnv *env, jobject self, jlong handle, jint index) {
    Doc *d = doc(handle);
    closePage(d);
    d->page = FPDF_LoadPage(d->document, index);
    if (!d->page) return 0;
    if (d->form) FORM_OnAfterLoadPage(d->page, d->form);
    return points(FPDF_GetPageWidthF(d->page)) << 32 | points(FPDF_GetPageHeightF(d->page));
}

// Draws the open page into RGBA pixels and closes it: the part at x, y of the page at its full size.
JNIEXPORT jboolean JNICALL PDF(draw)(JNIEnv *env, jobject self, jlong handle, jobject pixels, jint width, jint height,
                                     jint x, jint y, jint fullWidth, jint fullHeight, jint color) {
    Doc *d = doc(handle);
    void *data = (*env)->GetDirectBufferAddress(env, pixels);
    if (!d->page || !data || width <= 0 || height <= 0 || x < 0 || y < 0 || fullWidth <= 0 || fullHeight <= 0 ||
        (*env)->GetDirectBufferCapacity(env, pixels) / 4 / width < height) return JNI_FALSE;
    FPDF_BITMAP bitmap = FPDFBitmap_CreateEx(width, height, FPDFBitmap_BGRA, data, width * 4);
    if (!bitmap) return JNI_FALSE;
    // Only the drawing calls know the reversed byte order, so the background swaps red and blue itself.
    const unsigned c = (unsigned) color;
    FPDFBitmap_FillRect(bitmap, 0, 0, width, height, (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
    const int flags = FPDF_ANNOT | FPDF_REVERSE_BYTE_ORDER;
    FPDF_RenderPageBitmap(bitmap, d->page, -x, -y, fullWidth, fullHeight, 0, flags);
    if (d->form) FPDF_FFLDraw(d->form, bitmap, d->page, -x, -y, fullWidth, fullHeight, 0, flags);
    FPDFBitmap_Destroy(bitmap);
    closePage(d);
    return JNI_TRUE;
}

static uint16_t clamp(int value) { return value < 0 ? 0 : value > UINT16_MAX ? UINT16_MAX : value; }

// The characters of a page as shown, for `room` UTF-16 units: first all units, then left, top, right and bottom of
// each in 1/65535 of the page. Returns how many units there are, or -1 when the page cannot be read.
JNIEXPORT jint JNICALL PDF(text)(JNIEnv *env, jobject self, jlong handle, jint index, jobject out, jint room) {
    Doc *d = doc(handle);
    uint16_t *units = (*env)->GetDirectBufferAddress(env, out);
    if (!units || room <= 0 || (*env)->GetDirectBufferCapacity(env, out) / 10 < room) return -1;
    uint16_t *box = units + room;
    closePage(d);
    FPDF_PAGE page = FPDF_LoadPage(d->document, index);
    if (!page) return -1;
    FPDF_TEXTPAGE text = FPDFText_LoadPage(page);
    const int count = text ? FPDFText_CountChars(text) : -1;
    int used = count < 0 ? -1 : 0;
    for (int i = 0; i < count && used < room; i++) {
        const unsigned c = FPDFText_GetUnicode(text, i);
        // A sign without a meaning cannot be copied or found. Without the 2 that PDFium puts in place of a hyphen and
        // the line break behind it, a divided word is whole.
        if ((c < ' ' && c != '\t' && c != '\n' && c != '\r') || c > 0x10FFFF) continue;
        const int wide = c > 0xFFFF;
        if (used + wide >= room) break;
        FS_RECTF r = {0, 0, 0, 0};
        int x0 = 0, y0 = 0, x1 = 0, y1 = 0;
        if (FPDFText_GetLooseCharBox(text, i, &r) && r.left != r.right &&
            !(FPDF_PageToDevice(page, 0, 0, UINT16_MAX, UINT16_MAX, 0, r.left, r.top, &x0, &y0) &&
              FPDF_PageToDevice(page, 0, 0, UINT16_MAX, UINT16_MAX, 0, r.right, r.bottom, &x1, &y1))) x0 = x1 = 0;
        for (int k = 0; k <= wide; k++, used++) {
            units[used] = !wide ? c : k ? 0xDC00 | (c & 0x3FF) : 0xD800 | (c - 0x10000) >> 10;
            box[4 * used] = clamp(x0 < x1 ? x0 : x1);
            box[4 * used + 1] = clamp(y0 < y1 ? y0 : y1);
            box[4 * used + 2] = clamp(x0 < x1 ? x1 : x0);
            box[4 * used + 3] = clamp(y0 < y1 ? y1 : y0);
        }
    }
    if (text) FPDFText_ClosePage(text);
    FPDF_ClosePage(page);
    return used;
}

// 0 for what is no length: infinite by infinite, or less than nothing.
static uint16_t part(float value) { return value > 0 && value <= 1 ? (uint16_t) (value * UINT16_MAX) : 0; }

// Width and height of every page as shown, in parts of the longer side; 0 for one that cannot be read.
JNIEXPORT jboolean JNICALL PDF(sizes)(JNIEnv *env, jobject self, jlong handle, jobject out, jint count) {
    uint16_t *side = (*env)->GetDirectBufferAddress(env, out);
    if (!side || count <= 0 || (*env)->GetDirectBufferCapacity(env, out) / 4 < count) return JNI_FALSE;
    for (int i = 0; i < count; i++) {
        FS_SIZEF size = {0, 0};
        FPDF_GetPageSizeByIndexF(doc(handle)->document, i, &size);
        const float longer = fmaxf(size.width, size.height);
        side[2 * i] = part(size.width / longer);
        side[2 * i + 1] = part(size.height / longer);
    }
    return JNI_TRUE;
}

typedef struct {
    uint16_t *units;
    int used, room, count;
} Out;

static int pageUnit(FPDF_DOCUMENT document, FPDF_DEST dest) {
    const int page = dest ? FPDFDest_GetDestPageIndex(document, dest) : -1;
    return page >= 0 && page < UINT16_MAX ? page + 1 : 0;
}

// The links of the open page, each as left, top, right, bottom (see text), page + 1 or 0, length of the address, address.
// Files, scripts and other documents that a link can also name are left out. Returns how many there are.
JNIEXPORT jint JNICALL PDF(links)(JNIEnv *env, jobject self, jlong handle, jobject buffer) {
    Doc *d = doc(handle);
    Out out = {(*env)->GetDirectBufferAddress(env, buffer), 0, (int) ((*env)->GetDirectBufferCapacity(env, buffer) / 2), 0};
    if (!d->page || !out.units) return 0;
    int position = 0;
    FPDF_LINK link;
    while (FPDFLink_Enumerate(d->page, &position, &link)) {
        FS_RECTF r;
        int x0, y0, x1, y1;
        if (!FPDFLink_GetAnnotRect(link, &r) ||
            !FPDF_PageToDevice(d->page, 0, 0, UINT16_MAX, UINT16_MAX, 0, r.left, r.top, &x0, &y0) ||
            !FPDF_PageToDevice(d->page, 0, 0, UINT16_MAX, UINT16_MAX, 0, r.right, r.bottom, &x1, &y1)) continue;
        FPDF_ACTION action = FPDFLink_GetAction(link);
        const unsigned long type = action ? FPDFAction_GetType(action) : PDFACTION_GOTO;
        // One to another document names a page too, but of that one.
        const int page = type == PDFACTION_GOTO ? pageUnit(d->document, FPDFLink_GetDest(d->document, link)) : 0;
        char address[2048] = "";
        if (type == PDFACTION_URI &&
            FPDFAction_GetURIPath(d->document, action, address, sizeof address) > sizeof address) continue;
        const int length = (int) strnlen(address, sizeof address);
        if (!page && !length) continue;
        if (out.used + 6 + length > out.room) break;
        uint16_t *u = out.units + out.used;
        u[0] = clamp(x0 < x1 ? x0 : x1);
        u[1] = clamp(y0 < y1 ? y0 : y1);
        u[2] = clamp(x0 < x1 ? x1 : x0);
        u[3] = clamp(y0 < y1 ? y1 : y0);
        u[4] = page;
        u[5] = length;
        for (int i = 0; i < length; i++) u[6 + i] = (unsigned char) address[i];
        out.used += 6 + length;
        out.count++;
    }
    return out.count;
}

// Damaged files can link bookmarks in a circle: depth, room and number end that.
static void addBookmarks(Out *out, FPDF_DOCUMENT document, FPDF_BOOKMARK parent, int level) {
    for (FPDF_BOOKMARK b = FPDFBookmark_GetFirstChild(document, parent); b; b = FPDFBookmark_GetNextSibling(document, b)) {
        FPDF_DEST dest = FPDFBookmark_GetDest(document, b);
        FPDF_ACTION action = dest ? NULL : FPDFBookmark_GetAction(b);
        if (action && FPDFAction_GetType(action) == PDFACTION_GOTO) dest = FPDFAction_GetDest(document, action);
        uint16_t title[512];
        const unsigned long bytes = FPDFBookmark_GetTitle(b, title, sizeof title);
        const int length = bytes >= 2 && bytes <= sizeof title ? (int) (bytes / 2 - 1) : 0;
        if (out->used + 3 + length > out->room || out->count >= 10000) {
            out->room = 0;
            return;
        }
        uint16_t *u = out->units + out->used;
        u[0] = level;
        u[1] = pageUnit(document, dest);
        u[2] = length;
        memcpy(u + 3, title, length * sizeof *u);
        out->used += 3 + length;
        out->count++;
        if (level < 15) addBookmarks(out, document, b, level + 1);
        if (!out->room) return;
    }
}

// The bookmarks in reading order, each as level, page + 1 or 0, length of the title, title. Returns how many there are.
JNIEXPORT jint JNICALL PDF(outline)(JNIEnv *env, jobject self, jlong handle, jobject buffer) {
    Out out = {(*env)->GetDirectBufferAddress(env, buffer), 0, (int) ((*env)->GetDirectBufferCapacity(env, buffer) / 2), 0};
    if (out.units) addBookmarks(&out, doc(handle)->document, NULL, 0);
    return out.count;
}

JNIEXPORT void JNICALL PDF(close)(JNIEnv *env, jobject self, jlong handle) {
    Doc *d = doc(handle);
    closePage(d);
    if (d->form) FPDFDOC_ExitFormFillEnvironment(d->form);
    FPDF_CloseDocument(d->document);
    free(d);
}
