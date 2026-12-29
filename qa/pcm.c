// Feed mono 16 kHz f32le on stdin. For public test phrases only.
#include <stdio.h>
#include <string.h>
#include "tinyasr.h"
int main(int argc, char **argv) {
    if (argc != 4) return 2;
    char err[512] = {0};
    tinyasr_models *m = tinyasr_load_file(argv[1], argv[2], err, sizeof err);
    if (!m) { fprintf(stderr, "%s\n", err); return 1; }
    size_t chunk = tinyasr_chunk_ms(m) * 16;
    fprintf(stderr, "API %u, %zu samples, languages", tinyasr_version(), chunk);
    for (unsigned i=0; i<tinyasr_lang_count(m); ++i) fprintf(stderr, " %s", tinyasr_lang(m,i));
    fprintf(stderr, "\n");
    tinyasr_session *s = tinyasr_session_new(m, argv[3], NULL, 0, 0, err, sizeof err);
    if (!s) { fprintf(stderr, "%s\n", err); tinyasr_free(m); return 1; }
    float pcm[chunk];
    size_t n;
    while ((n=fread(pcm, sizeof(float), chunk, stdin))) {
        const char *json = tinyasr_session_push(s, pcm, n);
        if (strcmp(json, "[]")) puts(json);
    }
    puts(tinyasr_session_finish(s));
    tinyasr_session_free(s);
    tinyasr_free(m);
    return 0;
}
