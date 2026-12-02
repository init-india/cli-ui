#!/usr/bin/env bash
# Builds the native tools the app executes from nativeLibraryDir (Android W^X: only files there may run):
#   libproot.so + libproot-loader.so   — proot (Termux fork, GPL-2.0) for the Debian layer   [F-Droid build]
#   libbusybox.so                      — BusyBox 1.36 (GPL-2.0) for the Play build / fallback
# Needs: ANDROID_NDK_HOME (r27+), git, make, curl. Output: app/src/main/jniLibs/<abi>/
# NOTE: written for CI / F-Droid's build server; not run in the session that produced this repo.
set -euo pipefail
NDK=${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}
API=29
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=${WORK:-$ROOT/build/native}
PROOT_REPO=https://github.com/termux/proot.git
PROOT_REF=${PROOT_REF:-master}          # pin a commit for reproducible builds
TALLOC_VER=2.4.2
BUSYBOX_VER=1.36.1
mkdir -p "$WORK"
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64

declare -A TRIPLE=([arm64-v8a]=aarch64-linux-android [armeabi-v7a]=armv7a-linux-androideabi [x86_64]=x86_64-linux-android)

fetch() { [ -d "$WORK/$2" ] || { curl -fsSL "$1" | tar -xz -C "$WORK"; }; }
fetch "https://www.samba.org/ftp/talloc/talloc-$TALLOC_VER.tar.gz" "talloc-$TALLOC_VER"
fetch "https://busybox.net/downloads/busybox-$BUSYBOX_VER.tar.bz2" "busybox-$BUSYBOX_VER" 2>/dev/null || { [ -d "$WORK/busybox-$BUSYBOX_VER" ] || curl -fsSL "https://busybox.net/downloads/busybox-$BUSYBOX_VER.tar.bz2" | tar -xj -C "$WORK"; }
[ -d "$WORK/proot" ] || git clone --depth 1 -b "$PROOT_REF" "$PROOT_REPO" "$WORK/proot"

for ABI in "${!TRIPLE[@]}"; do
  T=${TRIPLE[$ABI]}; CC="$TC/bin/${T}${API}-clang"; AR="$TC/bin/llvm-ar"; OUT="$ROOT/app/src/main/jniLibs/$ABI"; mkdir -p "$OUT"
  PREFIX="$WORK/prefix-$ABI"; mkdir -p "$PREFIX/include" "$PREFIX/lib"

  # talloc as a static lib (proot's only dependency)
  ( cd "$WORK/talloc-$TALLOC_VER" && $CC -c -O2 -fPIC -D__STDC_WANT_LIB_EXT1__=1 -DHAVE_CONFIG_H=0 -I. -Ilib/replace talloc.c -o "$PREFIX/talloc.o" \
      && $AR rcs "$PREFIX/lib/libtalloc.a" "$PREFIX/talloc.o" && cp talloc.h "$PREFIX/include/" )

  # proot + loader
  make -C "$WORK/proot/src" clean >/dev/null 2>&1 || true
  make -C "$WORK/proot/src" CC="$CC" LD="$CC" STRIP="$TC/bin/llvm-strip" OBJCOPY="$TC/bin/llvm-objcopy" OBJDUMP="$TC/bin/llvm-objdump" \
       CFLAGS="-I$PREFIX/include -O2" LDFLAGS="-L$PREFIX/lib -static-libgcc" PROOT_UNBUNDLE_LOADER=. -j"$(nproc)"
  cp "$WORK/proot/src/proot" "$OUT/libproot.so"
  cp "$WORK/proot/src/loader/loader" "$OUT/libproot-loader.so" 2>/dev/null || true

  # busybox
  ( cd "$WORK/busybox-$BUSYBOX_VER" && make distclean >/dev/null && make android_ndk_defconfig >/dev/null \
      && make CROSS_COMPILE="$TC/bin/llvm-" CC="$CC" HOSTCC=gcc -j"$(nproc)" busybox && cp busybox "$OUT/libbusybox.so" )
  echo "built $ABI → $OUT"
done
