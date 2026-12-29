/* Copyright (c) 2026 Ordo contributors; SPDX-License-Identifier: GPL-3.0-or-later */
#include <jni.h>
#include <sys/mman.h>
#include <sys/resource.h>

#define PDF(name) Java_me_zhanghai_android_files_viewer_pdf_PdfNative_##name

// Pin the hard limit once, respecting even a stricter inherited soft limit. Subsequent
// jobs can move the soft limit in either direction, always within that ceiling.
JNIEXPORT jboolean JNICALL PDF(limit)(JNIEnv *env, jobject self, jlong bytes, jboolean install) {
    struct rlimit r;
    if (bytes <= 0 || (jlong)(rlim_t)bytes != bytes || (rlim_t)bytes == RLIM_INFINITY ||
        getrlimit(RLIMIT_AS, &r)) return JNI_FALSE;
    if (install) r.rlim_max = r.rlim_cur < (rlim_t)bytes ? r.rlim_cur : (rlim_t)bytes;
    r.rlim_cur = r.rlim_max < (rlim_t)bytes ? r.rlim_max : (rlim_t)bytes;
    const rlim_t hard = r.rlim_max, soft = r.rlim_cur;
    return !setrlimit(RLIMIT_AS, &r) && !getrlimit(RLIMIT_AS, &r) &&
           r.rlim_max == hard && r.rlim_cur == soft;
}

// API 24-26: MemoryFile's ashmem descriptor needs mmap, not streams or pwrite.
JNIEXPORT jobject JNICALL PDF(map)(JNIEnv *env, jobject self, jint fd, jint size, jboolean write) {
    if (size <= 0) return NULL;
    void *data = mmap(NULL, size, PROT_READ | (write ? PROT_WRITE : 0), MAP_SHARED, fd, 0);
    if (data == MAP_FAILED) return NULL;
    jobject buffer = (*env)->NewDirectByteBuffer(env, data, size);
    if (!buffer) munmap(data, size);
    return buffer;
}

JNIEXPORT void JNICALL PDF(unmap)(JNIEnv *env, jobject self, jobject buffer) {
    munmap((*env)->GetDirectBufferAddress(env, buffer), (*env)->GetDirectBufferCapacity(env, buffer));
}
