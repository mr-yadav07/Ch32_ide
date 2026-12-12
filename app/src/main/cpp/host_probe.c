#include <stdio.h>
#include <string.h>

#if !defined(__ANDROID__)
#error "This probe must be built with the Android NDK."
#endif
#if !defined(__aarch64__)
#error "This first probe is for Android arm64-v8a only."
#endif

int main(int argc, char **argv) {
    if (argc > 1 && strcmp(argv[1], "--ch32-probe") != 0) {
        fprintf(stderr, "Unknown argument: %s\n", argv[1]);
        return 2;
    }
    puts("CH32_ANDROID_HOST_PROBE_OK");
    puts("abi=arm64-v8a");
#ifdef __ANDROID_API__
    printf("android_api=%d\n", __ANDROID_API__);
#else
    puts("android_api=unknown");
#endif
    puts("compiler=Android_NDK_Clang");
    return 0;
}
