#!/bin/zsh
# Regenerate MicroPython headers after changing mpconfigport.h / bench_module.c, then ndk-build both ABIs.
A=/home/hatch/workspace/esp32-project-maker/app/src/main/cpp
export JAVA_HOME=~/workspace/tooling/jdk-17.0.20.1+1 ANDROID_HOME=~/workspace/tooling/android-sdk
cd ~/workspace/tooling/mp-android
cp $A/mpconfigport.h $A/bench_module.c . ; cp $A/port/* port/
rm -rf build-gen; make -j8 >/dev/null 2>&1 || { echo GEN FAILED; exit 1; }
cp build-gen/genhdr/{moduledefs.h,mpversion.h,qstrdefs.generated.h,root_pointers.h} $A/mp/genhdr/
cd $A/.. && $ANDROID_HOME/ndk/27.2.12479018/ndk-build NDK_PROJECT_PATH=/tmp/ndkout NDK_APPLICATION_MK=$A/Application.mk APP_BUILD_SCRIPT=$A/Android.mk NDK_OUT=$HOME/workspace/tooling/mp-android/ndkout NDK_LIBS_OUT=$HOME/workspace/tooling/mp-android/ndklibs -j8 2>&1 | grep -E "error|undefined|SharedLibrary|\*\*\*" | head -30
