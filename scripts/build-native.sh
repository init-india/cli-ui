#!/usr/bin/env bash
# Builds the native tools the app executes from nativeLibraryDir (Android W^X: only files there may run):
#   libproot.so + libproot-loader.so   proot (Termux fork, GPL-2.0) for the Debian layer
#   libbusybox.so                      BusyBox (GPL-2.0) for the Play build / fallback
# Needs: ANDROID_NDK_HOME (r27+), git, make, curl, python3. Output: app/src/main/jniLibs/<abi>/
set -euo pipefail
NDK=${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}
API=29
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=${WORK:-$ROOT/build/native}
ABIS=${ABIS:-"arm64-v8a armeabi-v7a x86_64"}
PROOT_REPO=https://github.com/termux/proot.git
PROOT_REF=${PROOT_REF:-master}          # pin a commit for reproducible builds
TALLOC_VER=2.4.2
BUSYBOX_VER=1.36.1
TC=$NDK/toolchains/llvm/prebuilt/linux-x86_64
mkdir -p "$WORK/src"

triple() { case $1 in arm64-v8a) echo aarch64-linux-android;; armeabi-v7a) echo armv7a-linux-androideabi;; x86_64) echo x86_64-linux-android;; esac; }

[ -f "$WORK/src/talloc.tgz" ] || curl -fsSL -o "$WORK/src/talloc.tgz" "https://www.samba.org/ftp/talloc/talloc-$TALLOC_VER.tar.gz"
[ -f "$WORK/src/busybox.tbz" ] || curl -fsSL -o "$WORK/src/busybox.tbz" "https://busybox.net/downloads/busybox-$BUSYBOX_VER.tar.bz2"
[ -d "$WORK/src/proot" ] || git clone --depth 1 -b "$PROOT_REF" "$PROOT_REPO" "$WORK/src/proot"

for ABI in $ABIS; do
  T=$(triple "$ABI"); CC="$TC/bin/${T}${API}-clang"; AR="$TC/bin/llvm-ar"
  OUT="$ROOT/app/src/main/jniLibs/$ABI"; P="$WORK/prefix-$ABI"; B="$WORK/build-$ABI"
  rm -rf "$B" && mkdir -p "$B" "$OUT" "$P/include" "$P/lib"

  # ---- talloc (static), configured with waf in cross-compile mode (answers as Termux does) ----
  tar -xzf "$WORK/src/talloc.tgz" -C "$B"
  ( cd "$B/talloc-$TALLOC_VER"
    cat > cross-answers.txt <<'ANS'
Checking uname sysname type: "Linux"
Checking uname machine type: "dontcare"
Checking uname release type: "dontcare"
Checking uname version type: "dontcare"
Checking simple C program: OK
building library support: OK
Checking for large file support: OK
Checking for -D_FILE_OFFSET_BITS=64: OK
Checking for WORDS_BIGENDIAN: OK
Checking for C99 vsnprintf: OK
Checking for HAVE_SECURE_MKSTEMP: OK
rpath library support: OK
-Wl,--version-script support: FAIL
Checking correct behavior of strtoll: OK
Checking correct behavior of strptime: OK
Checking for HAVE_IFACE_GETIFADDRS: OK
Checking for HAVE_IFACE_IFCONF: OK
Checking for HAVE_IFACE_IFREQ: OK
Checking getconf LFS_CFLAGS: OK
Checking for large file support without additional flags: OK
Checking for working strptime: OK
Checking for HAVE_SHARED_MMAP: OK
Checking for HAVE_MREMAP: OK
Checking for HAVE_INCOHERENT_MMAP: OK
Checking getconf large file support flags work: OK
ANS
    CC="$CC" AR="$AR" ./configure --prefix="$P" --disable-rpath --disable-python --cross-compile --cross-answers=cross-answers.txt >/dev/null
    make -j"$(nproc)" >/dev/null                      # waf builds talloc and libreplace with the right flags
    objs=$(find bin/default -name 'talloc*.o' -o -path '*lib/replace*' -name '*.o' | grep -v -E 'test|testsuite|pytalloc')
    echo "talloc objects: $objs"
    $AR rcs "$P/lib/libtalloc.a" $objs
    cp talloc.h "$P/include/" )

  # ---- proot + loader ----
  cp -r "$WORK/src/proot" "$B/proot"
  # newer NDKs reject implicit declarations: give this extension the header it forgot
  sed -i '1i #include <string.h>' "$B/proot/src/extension/ashmem_memfd/ashmem_memfd.c" 2>/dev/null || true
  # CFLAGS/LDFLAGS go in the environment so the makefile's own `+=` flags (e.g. -DPROOT_UNBUNDLE_LOADER) are kept
  CFLAGS="-I$P/include -O2 -Wno-error -Wno-deprecated-declarations" LDFLAGS="-L$P/lib -ltalloc" \
  make -C "$B/proot/src" CC="$CC" LD="$CC" STRIP="$TC/bin/llvm-strip" OBJCOPY="$TC/bin/llvm-objcopy" OBJDUMP="$TC/bin/llvm-objdump" \
       PROOT_UNBUNDLE_LOADER=. V=1 -j"$(nproc)" proot
  cp "$B/proot/src/proot" "$OUT/libproot.so"
  for l in "$B/proot/src/loader/loader" "$B/proot/src/loader.exe"; do [ -f "$l" ] && cp "$l" "$OUT/libproot-loader.so" && break; done
  [ -f "$B/proot/src/loader/loader-m32" ] && cp "$B/proot/src/loader/loader-m32" "$OUT/libproot-loader32.so" || true

  # ---- busybox (best effort: the Play build needs it, the F-Droid build works without) ----
  ( tar -xjf "$WORK/src/busybox.tbz" -C "$B" && cd "$B/busybox-$BUSYBOX_VER" \
    && make android_ndk_defconfig >/dev/null \
    && sed -i -e 's/^CONFIG_CROSS_COMPILER_PREFIX=.*/CONFIG_CROSS_COMPILER_PREFIX=""/' -e 's/^CONFIG_SYSROOT=.*/CONFIG_SYSROOT=""/' \
              -e 's/^CONFIG_EXTRA_CFLAGS=.*/CONFIG_EXTRA_CFLAGS="-Wno-error -Wno-int-conversion -Wno-implicit-function-declaration -Wno-incompatible-pointer-types"/' \
              -e 's/^CONFIG_EXTRA_LDFLAGS=.*/CONFIG_EXTRA_LDFLAGS=""/' -e 's/^CONFIG_EXTRA_LDLIBS=.*/CONFIG_EXTRA_LDLIBS=""/' .config \
    && for o in TC FEATURE_TC_INGRESS NSENTER UNSHARE MKSWAP SWAPON SWAPOFF IPCS IPCRM HUSH ; do sed -i "s/^CONFIG_$o=y/# CONFIG_$o is not set/" .config; done \
    && make oldconfig </dev/null >/dev/null \
    && make CC="$CC" AR="$AR" STRIP="$TC/bin/llvm-strip" HOSTCC=gcc -j"$(nproc)" busybox \
    && cp busybox "$OUT/libbusybox.so" ) || echo "WARNING: busybox for $ABI failed (continuing)"
  ls -la "$OUT"
done
