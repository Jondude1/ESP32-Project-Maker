// MicroPython config for the ESP32 Project Maker Android embed (Stage C1).
// Based on examples/embedding/mpconfigport.h (MIT, Damien P. George).
#include "port/mpconfigport_common.h"

#define MICROPY_CONFIG_ROM_LEVEL                (MICROPY_CONFIG_ROM_LEVEL_CORE_FEATURES)
#define MICROPY_ENABLE_COMPILER                 (1)
#define MICROPY_ENABLE_GC                       (1)
#define MICROPY_PY_GC                           (1)
#define MICROPY_ENABLE_EXTERNAL_IMPORT          (0)
#define MICROPY_PY_SYS                          (1)
#define MICROPY_PY_SYS_MODULES                  (1)
#define MICROPY_PY_FRAMEBUF                     (1)
#define MICROPY_PY_STRUCT                       (1)
#define MICROPY_PY_COLLECTIONS                  (1)
#define MICROPY_PY_MATH                         (1)
#define MICROPY_PY_IO                           (1)
#define MICROPY_PY_ERRNO                        (1)
#define MICROPY_ERROR_REPORTING                 (MICROPY_ERROR_REPORTING_NORMAL)
#define MICROPY_FLOAT_IMPL                      (MICROPY_FLOAT_IMPL_DOUBLE)
#define MICROPY_LONGINT_IMPL                    (MICROPY_LONGINT_IMPL_MPZ)
#define MICROPY_USE_INTERNAL_PRINTF             (0)
#define MICROPY_KBD_EXCEPTION                   (1)
#define MICROPY_ENABLE_SCHEDULER                (1)
#define MICROPY_PY_THREAD                       (0)
#define MICROPY_STACK_CHECK                     (0)

#define MICROPY_PY_SYS_PLATFORM "esp32-sim"
