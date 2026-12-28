/* CLI mínima do QuickJS-ng para o yt-dlp: --help e --script <arquivo> */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "quickjs.h"

static JSValue js_print(JSContext *ctx, JSValueConst this_val, int argc, JSValueConst *argv) {
    for (int i = 0; i < argc; i++) {
        size_t len;
        const char *s = JS_ToCStringLen(ctx, &len, argv[i]);
        if (!s) return JS_EXCEPTION;
        if (i) fputc(' ', stdout);
        fwrite(s, 1, len, stdout);
        JS_FreeCString(ctx, s);
    }
    fputc('\n', stdout);
    return JS_UNDEFINED;
}

static void dump_error(JSContext *ctx) {
    JSValue e = JS_GetException(ctx);
    const char *s = JS_ToCString(ctx, e);
    fprintf(stderr, "%s\n", s ? s : "erro JavaScript");
    JS_FreeCString(ctx, s);
    JS_FreeValue(ctx, e);
}

int main(int argc, char **argv) {
    if (argc != 3 || strcmp(argv[1], "--script") != 0) {
        printf("QuickJS-ng version %s\nusage: qjs --script file\n", JS_GetVersion());
        return argc == 2 && !strcmp(argv[1], "--help") ? 0 : 1;
    }
    FILE *f = fopen(argv[2], "rb");
    if (!f) { perror(argv[2]); return 1; }
    fseek(f, 0, SEEK_END);
    long n = ftell(f);
    rewind(f);
    char *src = malloc(n + 1);
    if (!src || fread(src, 1, n, f) != (size_t)n) { fprintf(stderr, "falha de leitura\n"); return 1; }
    src[n] = 0;
    fclose(f);

    JSRuntime *rt = JS_NewRuntime();
    JS_SetMaxStackSize(rt, 4 * 1024 * 1024);
    JSContext *ctx = JS_NewContext(rt);
    JSValue global = JS_GetGlobalObject(ctx);
    JSValue console = JS_NewObject(ctx);
    JS_SetPropertyStr(ctx, console, "log", JS_NewCFunction(ctx, js_print, "log", 1));
    JS_SetPropertyStr(ctx, global, "console", console);
    JS_SetPropertyStr(ctx, global, "print", JS_NewCFunction(ctx, js_print, "print", 1));
    JS_FreeValue(ctx, global);

    int rc = 0;
    JSValue r = JS_Eval(ctx, src, n, argv[2], JS_EVAL_TYPE_GLOBAL);
    if (JS_IsException(r)) { dump_error(ctx); rc = 1; }
    JS_FreeValue(ctx, r);
    JSContext *c;
    int job;
    while (!rc && (job = JS_ExecutePendingJob(rt, &c)) != 0)
        if (job < 0) { dump_error(c); rc = 1; }
    fflush(stdout);
    return rc; /* o processo termina; o SO libera a memória */
}
