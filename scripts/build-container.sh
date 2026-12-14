#!/usr/bin/env bash
set -euo pipefail

SOURCE_DIR="$(realpath /workspace)"
BUILD_ROOT="$(mktemp -d /var/tmp/specter-os-build.XXXXXX)"

cleanup() {
  case "${BUILD_ROOT}" in
    /var/tmp/specter-os-build.*) rm -rf -- "${BUILD_ROOT}" ;;
    *) echo "Refusing to remove unexpected build path: ${BUILD_ROOT}" >&2 ;;
  esac
}
trap cleanup EXIT

# Build on the container's Linux filesystem. Windows bind mounts do not reliably
# preserve the permissions and symlink behavior required by live-build.
tar -C "${SOURCE_DIR}" \
  --exclude=.git \
  --exclude=dist \
  --exclude='*SupaBase*' \
  --exclude='*supabase-secrets*' \
  --exclude=.env --exclude=.env.local \
  --exclude='*.iso' --exclude='*.img' --exclude='*.squashfs' \
  --exclude='__pycache__' --exclude=.gradle \
  -cf - . | tar -C "${BUILD_ROOT}" -xf -

cd "${BUILD_ROOT}"
bash os/build.sh

mkdir -p "${SOURCE_DIR}/dist"
shopt -s nullglob
artifacts=("${BUILD_ROOT}"/dist/*.iso "${BUILD_ROOT}"/dist/*.sha256)
if ((${#artifacts[@]} == 0)); then
  echo "Build completed without ISO artifacts." >&2
  exit 1
fi
cp -f "${artifacts[@]}" "${SOURCE_DIR}/dist/"
echo "Copied the ISO and checksum to ${SOURCE_DIR}/dist/"
