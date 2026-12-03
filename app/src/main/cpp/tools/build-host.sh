#!/bin/zsh
# Host (glibc) build of the SAME C sources as the Android library, so the JVM unit tests can run
# real MicroPython + the Kotlin bridge end-to-end on this machine. Output path is printed.
A=/home/hatch/workspace/esp32-project-maker/app/src/main/cpp
export JAVA_HOME=~/workspace/tooling/jdk-17.0.20.1+1
OUT=~/workspace/tooling/mp-android/host; mkdir -p $OUT
gcc -shared -fPIC -std=gnu99 -O1 -w -I$A -I$A/mp -I$A/mp/genhdr -I$JAVA_HOME/include -I$JAVA_HOME/include/linux \
  $A/bench_module.c $A/port/mphalport.c $A/mp/extmod/modframebuf.c $A/mp/shared/runtime/gchelper_generic.c $A/mp/py/*.c \
  -o $OUT/libmicropython_bench.so -lm && echo $OUT/libmicropython_bench.so
