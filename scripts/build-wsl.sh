#!/usr/bin/env bash
set -euo pipefail

if [ "$(id -u)" -ne 0 ]; then
  echo "Run this helper as root inside WSL." >&2
  exit 1
fi

SOURCE_DIR="$(realpath "${1:?Pass the repository path inside WSL}")"
BUILD_ROOT="$(mktemp -d /var/tmp/specter-os-build.XXXXXX)"

cleanup() {
  case "${BUILD_ROOT}" in
    /var/tmp/specter-os-build.*) rm -rf -- "${BUILD_ROOT}" ;;
    *) echo "Refusing to remove unexpected build path: ${BUILD_ROOT}" >&2 ;;
  esac
}
trap cleanup EXIT

apt-get update
apt-get install -y \
  live-build debootstrap debian-archive-keyring squashfs-tools xorriso \
  isolinux syslinux-common syslinux-efi grub-pc-bin grub-efi-amd64-bin \
  mtools dosfstools ca-certificates

# Work on WSL's Linux filesystem rather than /mnt/c (often OneDrive/NTFS).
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
