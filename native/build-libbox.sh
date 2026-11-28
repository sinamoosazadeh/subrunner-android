#!/usr/bin/env bash
# Build the official sing-box libbox Android AAR from pinned upstream source.
#
# This reproduces the official "android-main" variant from sing-box
# native/ffi build definition (experimental/libbox/ffi.json) so SubRunner runs
# the real production engine, not a mock or a third-party prebuilt binary.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
LOCK_FILE="${SCRIPT_DIR}/libbox.lock"

get_lock() { grep -E "^$1=" "${LOCK_FILE}" | head -1 | cut -d= -f2-; }

SING_BOX_REPO="$(get_lock SING_BOX_REPO)"
SING_BOX_TAG="$(get_lock SING_BOX_TAG)"
SING_BOX_COMMIT="$(get_lock SING_BOX_COMMIT)"
GOMOBILE_VERSION="$(get_lock GOMOBILE_VERSION)"
ANDROID_API="$(get_lock ANDROID_API)"
BUILD_TAGS="$(get_lock BUILD_TAGS)"
LDFLAGS="$(get_lock LDFLAGS)"

SRC_DIR="${REPO_ROOT}/libbox-build/sing-box"
OUT_DIR="${REPO_ROOT}/libbox-build/out"
ABIS="${SUB_RUNNER_ABIS:-arm64 arm}"

mkdir -p "${OUT_DIR}"

echo "== SubRunner libbox build =="
echo "tag=${SING_BOX_TAG} commit=${SING_BOX_COMMIT} abis=${ABIS}"
echo "ANDROID_HOME=${ANDROID_HOME:-<unset>} ANDROID_NDK_HOME=${ANDROID_NDK_HOME:-<unset>}"
go version
java -version 2>&1 | head -2

if [ ! -d "${SRC_DIR}/.git" ]; then
  rm -rf "${SRC_DIR}"
  git clone --quiet --depth 1 --branch "${SING_BOX_TAG}" "${SING_BOX_REPO}" "${SRC_DIR}"
fi
cd "${SRC_DIR}"
ACTUAL_COMMIT="$(git rev-parse HEAD)"
if [ "${ACTUAL_COMMIT}" != "${SING_BOX_COMMIT}" ]; then
  echo "FATAL: source commit mismatch: expected ${SING_BOX_COMMIT} got ${ACTUAL_COMMIT}" >&2
  exit 1
fi

# Install the exact gomobile toolchain the upstream Makefile pins.
if [ ! -x "$(go env GOPATH)/bin/gomobile" ]; then
  go install -v "github.com/sagernet/gomobile/cmd/gomobile@${GOMOBILE_VERSION}"
  go install -v "github.com/sagernet/gomobile/cmd/gobind@${GOMOBILE_VERSION}"
fi
export PATH="${PATH}:$(go env GOPATH)/bin"

build_one() {
  local go_arch="$1" aar_abi="$2"
  local out="${OUT_DIR}/libbox-${aar_abi}.aar"
  echo "== building libbox for android/${go_arch} -> ${aar_abi} =="
  rm -f "${out}"
  # -buildvcs is a `go build` flag, never a linker flag: pass it through GOFLAGS.
  GOFLAGS="${GOFLAGS:-} -buildvcs=false" gomobile bind -v \
    -target "android/${go_arch}" \
    -androidapi "${ANDROID_API}" \
    -javapkg=io.nekohasekai \
    -libname=box \
    -o "${out}" \
    -trimpath \
    -ldflags "${LDFLAGS}" \
    -tags "${BUILD_TAGS}" \
    ./experimental/libbox
  test -f "${out}" || { echo "FATAL: ${out} missing" >&2; exit 1; }
}

for abi in ${ABIS}; do
  case "${abi}" in
    arm64)  build_one arm64 arm64-v8a ;;
    arm)    build_one arm armeabi-v7a ;;
    amd64)  build_one amd64 x86_64 ;;
    *) echo "FATAL: unsupported ABI '${abi}'" >&2; exit 1 ;;
  esac
done

echo "== merging AARs =="
MERGE_INPUTS=()
for abi in ${ABIS}; do
  case "${abi}" in
    arm64) MERGE_INPUTS+=("${OUT_DIR}/libbox-arm64-v8a.aar") ;;
    arm)   MERGE_INPUTS+=("${OUT_DIR}/libbox-armeabi-v7a.aar") ;;
    amd64) MERGE_INPUTS+=("${OUT_DIR}/libbox-x86_64.aar") ;;
  esac
done
go run ./cmd/internal/merge_aar -output "${REPO_ROOT}/libbox-build/libbox.aar" "${MERGE_INPUTS[@]}"

echo "== verify AAR contents =="
python3 - "${REPO_ROOT}/libbox-build/libbox.aar" "${ABIS}" <<'PY'
import sys, zipfile
aar, abis = sys.argv[1], sys.argv[2].split()
want = {"arm64": "arm64-v8a", "arm": "armeabi-v7a", "amd64": "x86_64"}
with zipfile.ZipFile(aar) as z:
    names = z.namelist()
    ok = True
    if "classes.jar" not in names:
        print("MISSING classes.jar"); ok = False
    for a in abis:
        so = f"jni/{want[a]}/libbox.so"
        if so not in names:
            print(f"MISSING {so}"); ok = False
        else:
            print(f"OK {so} {z.getinfo(so).file_size} bytes")
    sys.exit(0 if ok else 1)
PY
echo "== libbox.aar ready: ${REPO_ROOT}/libbox-build/libbox.aar =="
