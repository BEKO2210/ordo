cmake_minimum_required(VERSION 3.6)

project(MaterialFiles C)

add_library(hiddenapi SHARED
        src/main/jni/hiddenapi.c)
target_compile_options(hiddenapi
        PRIVATE
        -Wall
        -Werror)

find_library(LOG_LIBRARY log)
add_library(syscall SHARED
        src/main/jni/syscall.c)
target_compile_options(syscall
        PRIVATE
        -Wall
        -Werror)
target_link_libraries(syscall
        PRIVATE
        ${LOG_LIBRARY})

# Only libc and JNI. The isolated renderer does not need Ordo's file system libraries.
add_library(pdfguard SHARED src/main/jni/pdfguard.c)
target_compile_options(pdfguard PRIVATE -Wall -Werror)

# PDFium, unpacked by unpackPdfium in build.gradle. Only the isolated renderer loads it.
add_library(pdfium SHARED IMPORTED)
set_target_properties(pdfium PROPERTIES IMPORTED_LOCATION ${PDFIUM}/${ANDROID_ABI}/lib/libpdfium.so)
add_library(ordopdf SHARED src/main/jni/ordopdf.c)
target_include_directories(ordopdf PRIVATE ${PDFIUM}/${ANDROID_ABI}/include)
target_compile_options(ordopdf PRIVATE -Wall -Werror)
target_link_libraries(ordopdf PRIVATE pdfium m)
