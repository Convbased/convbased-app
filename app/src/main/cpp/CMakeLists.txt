cmake_minimum_required(VERSION 3.22.1)
project(denoise C)

# Build RNNoise 0.2 with its built-in model using the library sources listed in Makefile.am and the JNI wrapper.
add_library(denoise SHARED
    rnnoise_jni.c
    rnnoise/src/denoise.c
    rnnoise/src/rnn.c
    rnnoise/src/pitch.c
    rnnoise/src/kiss_fft.c
    rnnoise/src/celt_lpc.c
    rnnoise/src/nnet.c
    rnnoise/src/nnet_default.c
    rnnoise/src/parse_lpcnet_weights.c
    rnnoise/src/rnnoise_data.c
    rnnoise/src/rnnoise_tables.c
)
target_include_directories(denoise PRIVATE rnnoise/include rnnoise/src)
# Keep optimizations on in debug builds. RNNoise runs every 10 ms.
target_compile_options(denoise PRIVATE -O2)
target_link_libraries(denoise m)
