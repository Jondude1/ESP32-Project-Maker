// `_bench` — the C side of the narrow BenchBridge (Stage C1, native MicroPython).
// Every function is a thin JNI call into the Kotlin object BenchBridge
// (@JvmStatic), so there is exactly ONE bus implementation (Kotlin).
// Also hosts the JNI entry points nativeRun / nativeStop for NativeRunner.kt.
#include <jni.h>
#include <string.h>
#include <stdlib.h>
#include <errno.h>
#include "py/runtime.h"
#include "py/obj.h"
#include "py/compile.h"
#include "py/gc.h"
#include "py/stackctrl.h"
#include "py/objstr.h"
#include "py/mphal.h"
#include "py/objmodule.h"
#include "py/qstr.h"
#include "shared/runtime/gchelper.h"
#include <stdio.h>

static JavaVM *g_vm;
static JNIEnv *g_env;            // env of the thread currently running MicroPython
static jclass g_bridge;          // global ref to BenchBridge
static volatile int g_running;

static jmethodID mid(const char *name, const char *sig) {
    jmethodID m = (*g_env)->GetStaticMethodID(g_env, g_bridge, name, sig);
    if (m == NULL) {
        (*g_env)->ExceptionClear(g_env);
        mp_raise_msg_varg(&mp_type_RuntimeError, MP_ERROR_TEXT("bridge method missing: %s"), name);
    }
    return m;
}

// Convert a pending Java exception into a Python exception (never returns if one is pending).
static void check_java(void) {
    if (!(*g_env)->ExceptionCheck(g_env)) return;
    jthrowable ex = (*g_env)->ExceptionOccurred(g_env);
    (*g_env)->ExceptionClear(g_env);
    char msg[160] = "java exception";
    int kind = 0; // 0 runtime, 1 value, 2 oserror(nodev), 3 stop
    jclass cls = (*g_env)->GetObjectClass(g_env, ex);
    jclass clsClass = (*g_env)->GetObjectClass(g_env, cls);
    jmethodID getName = (*g_env)->GetMethodID(g_env, clsClass, "getName", "()Ljava/lang/String;");
    jstring jn = (jstring)(*g_env)->CallObjectMethod(g_env, cls, getName);
    const char *name = (*g_env)->GetStringUTFChars(g_env, jn, NULL);
    if (strstr(name, "StopRequestedException")) kind = 3;
    else if (strstr(name, "IllegalArgument")) kind = 1;
    else if (strstr(name, "NoDevice") || strstr(name, "IOException")) kind = 2;
    (*g_env)->ReleaseStringUTFChars(g_env, jn, name);
    jclass thr = (*g_env)->FindClass(g_env, "java/lang/Throwable");
    jmethodID getMsg = (*g_env)->GetMethodID(g_env, thr, "getMessage", "()Ljava/lang/String;");
    jstring jm = (jstring)(*g_env)->CallObjectMethod(g_env, ex, getMsg);
    if ((*g_env)->ExceptionCheck(g_env)) (*g_env)->ExceptionClear(g_env);
    if (jm != NULL) {
        const char *m = (*g_env)->GetStringUTFChars(g_env, jm, NULL);
        strncpy(msg, m, sizeof(msg) - 1); msg[sizeof(msg) - 1] = 0;
        (*g_env)->ReleaseStringUTFChars(g_env, jm, m);
    }
    switch (kind) {
        case 3: mp_raise_msg(&mp_type_KeyboardInterrupt, MP_ERROR_TEXT("Stopped"));
        case 1: mp_raise_msg_varg(&mp_type_ValueError, MP_ERROR_TEXT("%s"), msg);
        case 2: mp_raise_OSError(ENODEV); // like a NACK on real I2C
        default: mp_raise_msg_varg(&mp_type_RuntimeError, MP_ERROR_TEXT("%s"), msg);
    }
}

static jbyteArray to_jbytes(mp_obj_t o) {
    mp_buffer_info_t bi;
    mp_get_buffer_raise(o, &bi, MP_BUFFER_READ);
    jbyteArray a = (*g_env)->NewByteArray(g_env, (jsize)bi.len);
    (*g_env)->SetByteArrayRegion(g_env, a, 0, (jsize)bi.len, (const jbyte *)bi.buf);
    return a;
}
static mp_obj_t from_jbytes(jbyteArray a) {
    if (a == NULL) return mp_const_none;
    jsize n = (*g_env)->GetArrayLength(g_env, a);
    vstr_t v; vstr_init_len(&v, n);
    (*g_env)->GetByteArrayRegion(g_env, a, 0, n, (jbyte *)v.buf);
    return mp_obj_new_bytes_from_vstr(&v);
}

#define CALL_INT(name, sig, ...) ({ jint r = (*g_env)->CallStaticIntMethod(g_env, g_bridge, mid(name, sig), __VA_ARGS__); check_java(); r; })
#define CALL_VOID(name, sig, ...) do { (*g_env)->CallStaticVoidMethod(g_env, g_bridge, mid(name, sig), __VA_ARGS__); check_java(); } while (0)

// ---- ints in / int out ----
static mp_obj_t b_pinMode(mp_obj_t p, mp_obj_t m) { CALL_VOID("pinMode", "(II)V", mp_obj_get_int(p), mp_obj_get_int(m)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_2(b_pinMode_o, b_pinMode);
static mp_obj_t b_pinWrite(mp_obj_t p, mp_obj_t v) { CALL_VOID("pinWrite", "(II)V", mp_obj_get_int(p), mp_obj_get_int(v)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_2(b_pinWrite_o, b_pinWrite);
static mp_obj_t b_pinRead(mp_obj_t p) { return mp_obj_new_int(CALL_INT("pinRead", "(I)I", mp_obj_get_int(p))); }
static MP_DEFINE_CONST_FUN_OBJ_1(b_pinRead_o, b_pinRead);
static mp_obj_t b_adcRead(mp_obj_t p) { return mp_obj_new_int(CALL_INT("adcRead", "(I)I", mp_obj_get_int(p))); }
static MP_DEFINE_CONST_FUN_OBJ_1(b_adcRead_o, b_adcRead);
static mp_obj_t b_pwmSet(mp_obj_t p, mp_obj_t f, mp_obj_t d) { CALL_VOID("pwmSet", "(III)V", mp_obj_get_int(p), mp_obj_get_int(f), mp_obj_get_int(d)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_3(b_pwmSet_o, b_pwmSet);
static mp_obj_t b_pwmStop(mp_obj_t p) { CALL_VOID("pwmStop", "(I)V", mp_obj_get_int(p)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_1(b_pwmStop_o, b_pwmStop);
static mp_obj_t b_ticksMs(void) {
    jlong r = (*g_env)->CallStaticLongMethod(g_env, g_bridge, mid("ticksMs", "()J")); check_java();
    return mp_obj_new_int_from_ll(r);
}
static MP_DEFINE_CONST_FUN_OBJ_0(b_ticksMs_o, b_ticksMs);
#include <time.h>
// Microsecond clock lives in C (no JNI round-trip): used by utime.ticks_us / time_pulse_us.
static mp_obj_t b_ticksUs(void) {
    struct timespec ts; clock_gettime(CLOCK_MONOTONIC, &ts);
    return mp_obj_new_int_from_ll((long long)ts.tv_sec * 1000000LL + ts.tv_nsec / 1000);
}
static MP_DEFINE_CONST_FUN_OBJ_0(b_ticksUs_o, b_ticksUs);
// Creates + registers an (empty) module and returns its globals dict, so the bootstrap can
// exec() a shim's source straight into a real module (MicroPython cannot call type(sys)(name)).
static mp_obj_t b_newModule(mp_obj_t name) {
    mp_obj_t m = mp_obj_new_module(qstr_from_str(mp_obj_str_get_str(name)));
    return MP_OBJ_FROM_PTR(((mp_obj_module_t *)MP_OBJ_TO_PTR(m))->globals);
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_newModule_o, b_newModule);
static mp_obj_t b_sleepMs(mp_obj_t ms) {
    CALL_VOID("sleepMs", "(J)V", (jlong)mp_obj_get_int(ms)); return mp_const_none;
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_sleepMs_o, b_sleepMs);

// ---- I2C ----
static mp_obj_t b_i2cScan(void) {
    jintArray a = (jintArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("i2cScan", "()[I")); check_java();
    jsize n = (*g_env)->GetArrayLength(g_env, a);
    jint *e = (*g_env)->GetIntArrayElements(g_env, a, NULL);
    mp_obj_t l = mp_obj_new_list(0, NULL);
    for (jsize i = 0; i < n; i++) mp_obj_list_append(l, mp_obj_new_int(e[i]));
    (*g_env)->ReleaseIntArrayElements(g_env, a, e, JNI_ABORT);
    return l;
}
static MP_DEFINE_CONST_FUN_OBJ_0(b_i2cScan_o, b_i2cScan);
static mp_obj_t b_i2cWrite(mp_obj_t addr, mp_obj_t buf) { CALL_VOID("i2cWrite", "(I[B)V", mp_obj_get_int(addr), to_jbytes(buf)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_2(b_i2cWrite_o, b_i2cWrite);
static mp_obj_t b_i2cRead(mp_obj_t addr, mp_obj_t n) {
    jbyteArray a = (jbyteArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("i2cRead", "(II)[B"), mp_obj_get_int(addr), mp_obj_get_int(n)); check_java();
    return from_jbytes(a);
}
static MP_DEFINE_CONST_FUN_OBJ_2(b_i2cRead_o, b_i2cRead);
static mp_obj_t b_i2cWriteRead(mp_obj_t addr, mp_obj_t buf, mp_obj_t n) {
    jbyteArray out = to_jbytes(buf);
    jbyteArray a = (jbyteArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("i2cWriteRead", "(I[BI)[B"), mp_obj_get_int(addr), out, mp_obj_get_int(n)); check_java();
    return from_jbytes(a);
}
static MP_DEFINE_CONST_FUN_OBJ_3(b_i2cWriteRead_o, b_i2cWriteRead);

// ---- SPI / UART ----
static mp_obj_t b_spiWrite(mp_obj_t buf) { CALL_VOID("spiWrite", "([B)V", to_jbytes(buf)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_1(b_spiWrite_o, b_spiWrite);
static mp_obj_t b_spiRead(mp_obj_t n) {
    jbyteArray a = (jbyteArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("spiRead", "(I)[B"), mp_obj_get_int(n)); check_java();
    return from_jbytes(a);
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_spiRead_o, b_spiRead);
static mp_obj_t b_spiWriteRead(mp_obj_t buf) {
    jbyteArray a = (jbyteArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("spiWriteRead", "([B)[B"), to_jbytes(buf)); check_java();
    return from_jbytes(a);
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_spiWriteRead_o, b_spiWriteRead);
static mp_obj_t b_uartWrite(mp_obj_t id, mp_obj_t buf) { CALL_VOID("uartWrite", "(I[B)V", mp_obj_get_int(id), to_jbytes(buf)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_2(b_uartWrite_o, b_uartWrite);
static mp_obj_t b_uartRead(mp_obj_t id, mp_obj_t n) {
    jbyteArray a = (jbyteArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("uartRead", "(II)[B"), mp_obj_get_int(id), mp_obj_get_int(n)); check_java();
    return from_jbytes(a);
}
static MP_DEFINE_CONST_FUN_OBJ_2(b_uartRead_o, b_uartRead);
static mp_obj_t b_uartAny(mp_obj_t id) { return mp_obj_new_int(CALL_INT("uartAny", "(I)I", mp_obj_get_int(id))); }
static MP_DEFINE_CONST_FUN_OBJ_1(b_uartAny_o, b_uartAny);

// ---- NeoPixel / touch ----
static mp_obj_t b_neoPixelWrite(mp_obj_t p, mp_obj_t buf) { CALL_VOID("neoPixelWrite", "(I[B)V", mp_obj_get_int(p), to_jbytes(buf)); return mp_const_none; }
static MP_DEFINE_CONST_FUN_OBJ_2(b_neoPixelWrite_o, b_neoPixelWrite);
static mp_obj_t b_touchRead(void) {
    jintArray a = (jintArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("touchRead", "()[I")); check_java();
    jsize n = (*g_env)->GetArrayLength(g_env, a);
    if (n < 2) return mp_const_none;
    jint e[2];
    (*g_env)->GetIntArrayRegion(g_env, a, 0, 2, e);
    mp_obj_t t[2] = { mp_obj_new_int(e[0]), mp_obj_new_int(e[1]) };
    return mp_obj_new_tuple(2, t);
}
static MP_DEFINE_CONST_FUN_OBJ_0(b_touchRead_o, b_touchRead);

// ---- sensors ----
static mp_obj_t b_dhtRead(mp_obj_t p) {
    jdoubleArray a = (jdoubleArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("dhtRead", "(I)[D"), mp_obj_get_int(p)); check_java();
    jdouble e[2];
    (*g_env)->GetDoubleArrayRegion(g_env, a, 0, 2, e);
    mp_obj_t t[2] = { mp_obj_new_float(e[0]), mp_obj_new_float(e[1]) };
    return mp_obj_new_tuple(2, t);
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_dhtRead_o, b_dhtRead);
static mp_obj_t b_sonarCm(mp_obj_t trig, mp_obj_t echo) {
    jdouble r = (*g_env)->CallStaticDoubleMethod(g_env, g_bridge, mid("sonarCm", "(II)D"), mp_obj_get_int(trig), mp_obj_get_int(echo)); check_java();
    return mp_obj_new_float(r);
}
static MP_DEFINE_CONST_FUN_OBJ_2(b_sonarCm_o, b_sonarCm);
static mp_obj_t b_ld2410Read(mp_obj_t tx, mp_obj_t rx) {
    jdoubleArray a = (jdoubleArray)(*g_env)->CallStaticObjectMethod(g_env, g_bridge, mid("ld2410Read", "(II)[D"), mp_obj_get_int(tx), mp_obj_get_int(rx)); check_java();
    jdouble e[2];
    (*g_env)->GetDoubleArrayRegion(g_env, a, 0, 2, e);
    mp_obj_t t[2] = { mp_obj_new_float(e[0]), mp_obj_new_float(e[1]) };
    return mp_obj_new_tuple(2, t);
}
static MP_DEFINE_CONST_FUN_OBJ_2(b_ld2410Read_o, b_ld2410Read);
static mp_obj_t b_micLevel(mp_obj_t p) { return mp_obj_new_int(CALL_INT("micLevel", "(I)I", mp_obj_get_int(p))); }
static MP_DEFINE_CONST_FUN_OBJ_1(b_micLevel_o, b_micLevel);

// ---- console ----
// JNI's NewStringUTF wants *modified* UTF-8 (CheckJNI aborts on anything else): keep valid 1-3 byte
// sequences, replace everything else (bad bytes, 4-byte emoji, split sequences) with '?'.
static void emit_line(const char *s, size_t n) {
    char *tmp = malloc(n + 1);
    size_t o = 0;
    for (size_t i = 0; i < n;) {
        unsigned char c = (unsigned char)s[i];
        size_t len = c < 0x80 ? 1 : (c >= 0xC2 && c < 0xE0) ? 2 : (c >= 0xE0 && c < 0xF0) ? 3 : 0;
        int ok = len > 0 && i + len <= n && c != 0;
        for (size_t k = 1; ok && k < len; k++) ok = ((unsigned char)s[i + k] & 0xC0) == 0x80;
        if (ok && len == 3) { // reject overlongs and surrogates
            unsigned cp = ((c & 0x0F) << 12) | (((unsigned char)s[i + 1] & 0x3F) << 6) | ((unsigned char)s[i + 2] & 0x3F);
            ok = cp >= 0x800 && !(cp >= 0xD800 && cp <= 0xDFFF);
        }
        if (ok) { memcpy(tmp + o, s + i, len); o += len; i += len; }
        else { tmp[o++] = '?'; i++; }
    }
    tmp[o] = 0;
    jstring js = (*g_env)->NewStringUTF(g_env, tmp);
    free(tmp);
    if (js == NULL) { (*g_env)->ExceptionClear(g_env); return; }
    (*g_env)->CallStaticVoidMethod(g_env, g_bridge,
        (*g_env)->GetStaticMethodID(g_env, g_bridge, "printLine", "(Ljava/lang/String;)V"), js);
    if ((*g_env)->ExceptionCheck(g_env)) (*g_env)->ExceptionClear(g_env);
    (*g_env)->DeleteLocalRef(g_env, js);
}
static char line_buf[512];
static size_t line_len;
void bench_stdout(const char *str, size_t len) {
    if (g_env == NULL) return;
    for (size_t i = 0; i < len; i++) {
        char c = str[i];
        if (c == '\r') continue;
        if (c == '\n' || line_len == sizeof(line_buf) - 1) {
            emit_line(line_buf, line_len);
            line_len = 0;
            if (c == '\n') continue;
        }
        line_buf[line_len++] = c;
    }
}
static void flush_stdout(void) { if (line_len) { emit_line(line_buf, line_len); line_len = 0; } }
static mp_obj_t b_printLine(mp_obj_t s) {
    size_t n; const char *c = mp_obj_str_get_data(s, &n);
    emit_line(c, n); return mp_const_none;
}
static MP_DEFINE_CONST_FUN_OBJ_1(b_printLine_o, b_printLine);

static const mp_rom_map_elem_t bench_globals_table[] = {
    { MP_ROM_QSTR(MP_QSTR___name__), MP_ROM_QSTR(MP_QSTR__bench) },
    { MP_ROM_QSTR(MP_QSTR_pinMode), MP_ROM_PTR(&b_pinMode_o) },
    { MP_ROM_QSTR(MP_QSTR_pinWrite), MP_ROM_PTR(&b_pinWrite_o) },
    { MP_ROM_QSTR(MP_QSTR_pinRead), MP_ROM_PTR(&b_pinRead_o) },
    { MP_ROM_QSTR(MP_QSTR_adcRead), MP_ROM_PTR(&b_adcRead_o) },
    { MP_ROM_QSTR(MP_QSTR_pwmSet), MP_ROM_PTR(&b_pwmSet_o) },
    { MP_ROM_QSTR(MP_QSTR_pwmStop), MP_ROM_PTR(&b_pwmStop_o) },
    { MP_ROM_QSTR(MP_QSTR_ticksMs), MP_ROM_PTR(&b_ticksMs_o) },
    { MP_ROM_QSTR(MP_QSTR_sleepMs), MP_ROM_PTR(&b_sleepMs_o) },
    { MP_ROM_QSTR(MP_QSTR_ticksUs), MP_ROM_PTR(&b_ticksUs_o) },
    { MP_ROM_QSTR(MP_QSTR_newModule), MP_ROM_PTR(&b_newModule_o) },
    { MP_ROM_QSTR(MP_QSTR_i2cScan), MP_ROM_PTR(&b_i2cScan_o) },
    { MP_ROM_QSTR(MP_QSTR_i2cWrite), MP_ROM_PTR(&b_i2cWrite_o) },
    { MP_ROM_QSTR(MP_QSTR_i2cRead), MP_ROM_PTR(&b_i2cRead_o) },
    { MP_ROM_QSTR(MP_QSTR_i2cWriteRead), MP_ROM_PTR(&b_i2cWriteRead_o) },
    { MP_ROM_QSTR(MP_QSTR_spiWrite), MP_ROM_PTR(&b_spiWrite_o) },
    { MP_ROM_QSTR(MP_QSTR_spiRead), MP_ROM_PTR(&b_spiRead_o) },
    { MP_ROM_QSTR(MP_QSTR_spiWriteRead), MP_ROM_PTR(&b_spiWriteRead_o) },
    { MP_ROM_QSTR(MP_QSTR_uartWrite), MP_ROM_PTR(&b_uartWrite_o) },
    { MP_ROM_QSTR(MP_QSTR_uartRead), MP_ROM_PTR(&b_uartRead_o) },
    { MP_ROM_QSTR(MP_QSTR_uartAny), MP_ROM_PTR(&b_uartAny_o) },
    { MP_ROM_QSTR(MP_QSTR_neoPixelWrite), MP_ROM_PTR(&b_neoPixelWrite_o) },
    { MP_ROM_QSTR(MP_QSTR_touchRead), MP_ROM_PTR(&b_touchRead_o) },
    { MP_ROM_QSTR(MP_QSTR_dhtRead), MP_ROM_PTR(&b_dhtRead_o) },
    { MP_ROM_QSTR(MP_QSTR_sonarCm), MP_ROM_PTR(&b_sonarCm_o) },
    { MP_ROM_QSTR(MP_QSTR_ld2410Read), MP_ROM_PTR(&b_ld2410Read_o) },
    { MP_ROM_QSTR(MP_QSTR_micLevel), MP_ROM_PTR(&b_micLevel_o) },
    { MP_ROM_QSTR(MP_QSTR_printLine), MP_ROM_PTR(&b_printLine_o) },
};
static MP_DEFINE_CONST_DICT(bench_globals, bench_globals_table);
const mp_obj_module_t bench_user_module = { .base = { &mp_type_module }, .globals = (mp_obj_dict_t *)&bench_globals };
MP_REGISTER_MODULE(MP_QSTR__bench, bench_user_module);

// ---- JNI entry points (class com.jondude.esp32projectmaker.runtime.NativeRunner) ----
#define GC_HEAP_BYTES (2 * 1024 * 1024)

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) { g_vm = vm; return JNI_VERSION_1_6; }

// Runs `bootstrap` (python source that installs the shim modules) then `code`.
// Returns NULL on clean finish, else the uncaught-exception text (already printed to console).
JNIEXPORT jstring JNICALL Java_com_jondude_esp32projectmaker_runtime_NativeRunner_nativeRun(
    JNIEnv *env, jobject self, jstring jboot, jstring jcode) {
    g_env = env;
    if (g_bridge == NULL) {
        jclass c = (*env)->FindClass(env, "com/jondude/esp32projectmaker/runtime/BenchBridge");
        if (c == NULL) return (*env)->NewStringUTF(env, "BenchBridge class not found");
        g_bridge = (jclass)(*env)->NewGlobalRef(env, c);
    }
    const char *boot = (*env)->GetStringUTFChars(env, jboot, NULL);
    const char *code = (*env)->GetStringUTFChars(env, jcode, NULL);
    char *heap = malloc(GC_HEAP_BYTES);
    if (heap == NULL) return (*env)->NewStringUTF(env, "out of memory for MicroPython heap");
    int stack_top;
    mp_stack_set_top(&stack_top);
    gc_init(heap, heap + GC_HEAP_BYTES);
    mp_init();
    line_len = 0;
    g_running = 1;
    char errbuf[256]; errbuf[0] = 0;
    int failed = 0;
    for (int pass = 0; pass < 2 && !failed; pass++) {
        const char *src = pass == 0 ? boot : code;
        nlr_buf_t nlr;
        if (nlr_push(&nlr) == 0) {
            mp_lexer_t *lex = mp_lexer_new_from_str_len(pass == 0 ? MP_QSTR__lt_bootstrap_gt_ : MP_QSTR__lt_stdin_gt_, src, strlen(src), 0);
            qstr sn = lex->source_name;
            mp_parse_tree_t pt = mp_parse(lex, MP_PARSE_FILE_INPUT);
            mp_obj_t fun = mp_compile(&pt, sn, false);
            mp_call_function_0(fun);
            nlr_pop();
        } else {
            mp_obj_t exc = (mp_obj_t)nlr.ret_val;
            flush_stdout();
            if (mp_obj_is_subclass_fast(MP_OBJ_FROM_PTR(mp_obj_get_type(exc)), MP_OBJ_FROM_PTR(&mp_type_KeyboardInterrupt))) {
                emit_line("Stopped.", 8);               // Stop button: no traceback noise
                strcpy(errbuf, "Stopped");
            } else {
                mp_obj_print_exception(&mp_plat_print, exc);   // real MicroPython traceback -> console
                flush_stdout();
                vstr_t v; mp_print_t pr; vstr_init_print(&v, 64, &pr);
                mp_obj_print_helper(&pr, exc, PRINT_EXC);
                snprintf(errbuf, sizeof(errbuf), "%s", vstr_null_terminated_str(&v));
            }
            failed = 1;
        }
    }
    flush_stdout();
    mp_deinit();
    g_running = 0;
    free(heap);
    (*env)->ReleaseStringUTFChars(env, jboot, boot);
    (*env)->ReleaseStringUTFChars(env, jcode, code);
    g_env = NULL;
    return failed ? (*env)->NewStringUTF(env, errbuf) : NULL;
}

JNIEXPORT void JNICALL Java_com_jondude_esp32projectmaker_runtime_NativeRunner_nativeStop(JNIEnv *env, jobject self) {
    if (g_running) mp_sched_keyboard_interrupt();   // interrupts even `while True: pass`
}

// ---- runtime glue normally supplied by the port (cf. ports/embed/port/embed_util.c) ----
void gc_collect(void) {
    gc_collect_start();
    gc_helper_collect_regs_and_stack();
    gc_collect_end();
}
void nlr_jump_fail(void *val) { abort(); }

// The sim has no filesystem: open() always fails honestly.
#include "py/builtin.h"
static mp_obj_t sim_open(size_t n_args, const mp_obj_t *args, mp_map_t *kwargs) {
    mp_raise_msg(&mp_type_OSError, MP_ERROR_TEXT("no filesystem in the simulator"));
}
MP_DEFINE_CONST_FUN_OBJ_KW(mp_builtin_open_obj, 1, sim_open);
