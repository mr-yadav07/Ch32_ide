/*
 * Executes the packaged LLD binary with argv[0] set to "ld.lld".
 * Android APK native-library files need a lib*.so name, while LLD selects
 * the GNU linker personality from argv[0].
 */
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

int main(int argc, char **argv) {
    const char *real_linker = getenv("CH32_LLD_REAL");
    if (real_linker == NULL || real_linker[0] == '\0') {
        fputs("CH32_LLD_REAL is not configured\n", stderr);
        return 127;
    }

    char **args = calloc((size_t)argc + 1, sizeof(char *));
    if (args == NULL) {
        perror("calloc");
        return 127;
    }
    args[0] = (char *)"ld.lld";
    for (int i = 1; i < argc; ++i) {
        args[i] = argv[i];
    }
    args[argc] = NULL;

    execv(real_linker, args);
    perror("execv(ld.lld)");
    return errno == ENOENT ? 127 : 126;
}
