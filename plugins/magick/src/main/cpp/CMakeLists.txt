cmake_minimum_required(VERSION 3.22.1)
project(prism_magick C)

option(PRISM_MAGICK_STATIC_DIR "Directory containing statically compiled ImageMagick 7 + delegate .a archives for this ABI" "")

add_library(prism_magick SHARED
    magick_wand_jni.c
)

target_compile_options(prism_magick PRIVATE
    -O2
    -Wall
    -Wextra
    -Wno-unused-parameter
)

target_link_options(prism_magick PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,-z,noexecstack
    -Wl,--gc-sections
)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)
find_library(dl-lib dl)

# When PRISM_MAGICK_STATIC_DIR/<ANDROID_ABI>/libMagickWand-7.a is provided (via build-native.sh),
# link ImageMagick + all delegates statically into this single self-contained libprism_magick.so
# (OpenMP disabled so no loose libomp.so or libc++_shared.so is needed).
if(PRISM_MAGICK_STATIC_DIR)
    if(NOT EXISTS "${PRISM_MAGICK_STATIC_DIR}/${ANDROID_ABI}/libMagickWand-7.a")
        message(FATAL_ERROR
            "PRISM_MAGICK_STATIC_DIR is set to '${PRISM_MAGICK_STATIC_DIR}', "
            "but '${PRISM_MAGICK_STATIC_DIR}/${ANDROID_ABI}/libMagickWand-7.a' was not found. "
            "Run plugins/magick/build-native.sh for ABI '${ANDROID_ABI}' or unset prism.magickStaticDir.")
    endif()
    set(IM_LIB_DIR "${PRISM_MAGICK_STATIC_DIR}/${ANDROID_ABI}")
    target_compile_definitions(prism_magick PRIVATE
        PRISM_MAGICK_STATIC_LINK=1
        MAGICKCORE_QUANTUM_DEPTH=16
        MAGICKCORE_HDRI_ENABLE=1
    )
    if(EXISTS "${IM_LIB_DIR}/include")
        target_include_directories(prism_magick PRIVATE "${IM_LIB_DIR}/include")
    elseif(EXISTS "${PRISM_MAGICK_STATIC_DIR}/include")
        target_include_directories(prism_magick PRIVATE "${PRISM_MAGICK_STATIC_DIR}/include")
    endif()
    set(IM_STATIC_LIBS
        "${IM_LIB_DIR}/libMagickWand-7.a"
        "${IM_LIB_DIR}/libMagickCore-7.a"
    )
    foreach(delegate
        libtiff.a
        libjpeg.a
        libpng16.a
        libwebp.a
        libwebpdemux.a
        libwebpmux.a
        libsharpyuv.a
        libopenjp2.a
        libfreetype.a
        libxml2.a
        liblcms2.a
        libbz2.a
        liblzma.a
        libz.a
    )
        if(EXISTS "${IM_LIB_DIR}/${delegate}")
            list(APPEND IM_STATIC_LIBS "${IM_LIB_DIR}/${delegate}")
        endif()
    endforeach()
    target_link_libraries(prism_magick
        -Wl,--start-group
        ${IM_STATIC_LIBS}
        -Wl,--end-group
        ${jnigraphics-lib}
        ${log-lib}
        ${dl-lib}
        m
    )
else()
    target_link_libraries(prism_magick
        ${jnigraphics-lib}
        ${log-lib}
        ${dl-lib}
    )
endif()
