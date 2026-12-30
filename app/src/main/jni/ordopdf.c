/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
// The only door to PDFium. Loaded in the isolated :pdf process alone, called from one thread, never trusted by the app.
#define _GNU_SOURCE
#include <errno.h>
#include <jni.h>
#include <limits.h>
#include <math.h>
#include <stdlib.h>
#include <sys/stat.h>
#include <unistd.h>

#include "fpdf_formfill.h"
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

// 0 when the file is damaged or needs a password. The caller keeps the descriptor open until close().
JNIEXPORT jlong JNICALL PDF(open)(JNIEnv *env, jobject self, jint fd) {
    struct stat status;
    // PDFium counts in unsigned long, 32 bits on 32-bit devices.
    if (fstat(fd, &status) || status.st_size <= 0 || (unsigned long long) status.st_size > ULONG_MAX) return 0;
    Doc *d = calloc(1, sizeof(Doc));
    if (!d) return 0;
    d->fd = fd;
    d->access.m_FileLen = (unsigned long) status.st_size;
    d->access.m_GetBlock = readBlock;
    d->access.m_Param = d;
    d->document = FPDF_LoadCustomDocument(&d->access, NULL);
    if (!d->document) {
        free(d);
        return 0;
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

// Draws the open page into RGBA pixels and closes it.
JNIEXPORT jboolean JNICALL PDF(draw)(JNIEnv *env, jobject self, jlong handle, jobject pixels, jint width, jint height,
                                     jint color) {
    Doc *d = doc(handle);
    void *data = (*env)->GetDirectBufferAddress(env, pixels);
    if (!d->page || !data || width <= 0 || height <= 0 ||
        (*env)->GetDirectBufferCapacity(env, pixels) / 4 / width < height) return JNI_FALSE;
    FPDF_BITMAP bitmap = FPDFBitmap_CreateEx(width, height, FPDFBitmap_BGRA, data, width * 4);
    if (!bitmap) return JNI_FALSE;
    // Only the drawing calls know the reversed byte order, so the background swaps red and blue itself.
    const unsigned c = (unsigned) color;
    FPDFBitmap_FillRect(bitmap, 0, 0, width, height, (c & 0xFF00FF00) | (c >> 16 & 0xFF) | (c & 0xFF) << 16);
    const int flags = FPDF_ANNOT | FPDF_REVERSE_BYTE_ORDER;
    FPDF_RenderPageBitmap(bitmap, d->page, 0, 0, width, height, 0, flags);
    if (d->form) FPDF_FFLDraw(d->form, bitmap, d->page, 0, 0, width, height, 0, flags);
    FPDFBitmap_Destroy(bitmap);
    closePage(d);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL PDF(close)(JNIEnv *env, jobject self, jlong handle) {
    Doc *d = doc(handle);
    closePage(d);
    if (d->form) FPDFDOC_ExitFormFillEnvironment(d->form);
    FPDF_CloseDocument(d->document);
    free(d);
}
