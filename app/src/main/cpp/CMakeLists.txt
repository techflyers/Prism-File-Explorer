cmake_minimum_required(VERSION 3.22.1)
project(prism_magick C)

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
)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)
find_library(dl-lib dl)

target_link_libraries(prism_magick
    ${jnigraphics-lib}
    ${log-lib}
    ${dl-lib}
)
