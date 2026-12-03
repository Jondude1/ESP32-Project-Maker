# Native MicroPython v1.24.1 (embed-style build) + `_bench` JNI bridge.
# Generated headers in mp/genhdr come from `make` in tooling/mp-android (see docs/NATIVE-ATTEMPT.md).
LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := micropython_bench
MP_PY := $(wildcard $(LOCAL_PATH)/mp/py/*.c)
LOCAL_SRC_FILES := bench_module.c port/mphalport.c mp/extmod/modframebuf.c \
    mp/shared/runtime/gchelper_generic.c $(patsubst $(LOCAL_PATH)/%,%,$(MP_PY))
LOCAL_C_INCLUDES := $(LOCAL_PATH) $(LOCAL_PATH)/mp $(LOCAL_PATH)/mp/genhdr
LOCAL_CFLAGS := -std=gnu99 -Os -fdata-sections -ffunction-sections -Wno-unused-parameter -Wno-sign-compare -Wno-missing-field-initializers
LOCAL_LDFLAGS := -Wl,--gc-sections -Wl,-z,max-page-size=16384
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)
