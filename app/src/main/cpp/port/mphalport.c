// stdout is routed to the Kotlin console via bench_module.c.
#include <stddef.h>
#include <string.h>
#include "py/mphal.h"
extern void bench_stdout(const char *str, size_t len);
void mp_hal_stdout_tx_strn_cooked(const char *str, size_t len) { bench_stdout(str, len); }
mp_uint_t mp_hal_stdout_tx_strn(const char *str, size_t len) { bench_stdout(str, len); return len; }
void mp_hal_stdout_tx_str(const char *str) { bench_stdout(str, strlen(str)); }
void mp_hal_set_interrupt_char(int c) { (void)c; }
