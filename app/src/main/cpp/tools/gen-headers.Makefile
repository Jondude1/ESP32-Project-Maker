# Generates MicroPython's qstr/module headers for the Android embed (host-side step).
MICROPYTHON_TOP = $(HOME)/workspace/tooling/micropython-src
BUILD = build-gen
include $(MICROPYTHON_TOP)/py/mkenv.mk
include $(TOP)/py/py.mk
MICROPY_ROM_TEXT_COMPRESSION ?= 0
CFLAGS += -I. -I$(TOP) -I$(BUILD) -I$(JAVA_HOME)/include -I$(JAVA_HOME)/include/linux
CFLAGS += -Wall -std=c99
SRC_QSTR += $(TOP)/extmod/modframebuf.c $(CURDIR)/bench_module.c
GENHDR_OUTPUT = $(addprefix $(BUILD)/genhdr/, moduledefs.h mpversion.h qstrdefs.generated.h root_pointers.h)
.PHONY: all
all: $(GENHDR_OUTPUT)
include $(TOP)/py/mkrules.mk
