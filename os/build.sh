#!/usr/bin/env bash
set -euo pipefail

# Specter OS Bootable ISO Builder (Debian live-build)
# Produces a hybrid UEFI + BIOS bootable live & installable ISO.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OS_DIR="${ROOT_DIR}/os"
DIST_DIR="${ROOT_DIR}/dist"
VERSION="$(cat "${ROOT_DIR}/VERSION" | tr -d '[:space:]')"
SUITE="${SPECTER_SUITE:-bookworm}"
ISO_NAME="specter-os-${VERSION}-amd64.iso"

if [ "$(id -u)" -ne 0 ]; then
  echo "Error: os/build.sh must be run as root (use: sudo ./os/build.sh)" >&2
  exit 1
fi

if ! command -v lb >/dev/null 2>&1; then
  echo "Error: 'live-build' (lb) is not installed. Run: sudo apt-get install -y live-build debootstrap squashfs-tools xorriso" >&2
  exit 1
fi

echo "============================================================"
echo " Building Specter OS ${VERSION} (Base: Debian ${SUITE})"
echo "============================================================"

# Stage Specter OS custom software into the chroot overlay
OPT_SPECTER="${OS_DIR}/config/includes.chroot/opt/specter"
rm -rf "${OPT_SPECTER}"
mkdir -p "${OPT_SPECTER}"
cp -r "${ROOT_DIR}/specter-ai" "${OPT_SPECTER}/specter-ai"
cp -r "${ROOT_DIR}/specter-bridge" "${OPT_SPECTER}/specter-bridge"
cp -r "${ROOT_DIR}/specter-ui" "${OPT_SPECTER}/specter-ui"
cp -r "${ROOT_DIR}/specter-studio" "${OPT_SPECTER}/specter-studio"
cp -r "${ROOT_DIR}/wall-street-edge" "${OPT_SPECTER}/wall-street-edge"
if [ -f "${ROOT_DIR}/specter-mobile/spectre-mobile.apk" ]; then
  mkdir -p "${OPT_SPECTER}/downloads"
  cp "${ROOT_DIR}/specter-mobile/spectre-mobile.apk" "${OPT_SPECTER}/downloads/spectre-mobile.apk"
fi

# Ensure hook scripts have executable permissions and LF line endings
chmod +x "${OS_DIR}"/config/hooks/live/*.hook.chroot
sed -i 's/\r$//' "${OS_DIR}"/config/hooks/live/*.hook.chroot

cd "${OS_DIR}"

lb clean --purge || true

lb config \
  --mode debian \
  --distribution "${SUITE}" \
  --architectures amd64 \
  --archive-areas "main contrib non-free non-free-firmware" \
  --mirror-bootstrap "http://deb.debian.org/debian/" \
  --mirror-chroot "http://deb.debian.org/debian/" \
  --mirror-binary "http://deb.debian.org/debian/" \
  --mirror-chroot-security "http://security.debian.org/debian-security/" \
  --mirror-binary-security "http://security.debian.org/debian-security/" \
  --debian-installer none \
  --binary-images iso-hybrid \
  --bootloaders "grub-efi,syslinux" \
  --bootappend-live "boot=live components quiet splash username=specter user-fullname=Specter_User hostname=specter-os persistence" \
  --iso-application "Specter OS ${VERSION}" \
  --iso-volume "SPECTER_OS" \
  --apt-recommends true \
  --updates true \
  --security true \
  --cache true

lb build

mkdir -p "${DIST_DIR}"
BUILT_ISO="$(ls -1 "${OS_DIR}"/*.hybrid.iso "${OS_DIR}"/*.iso 2>/dev/null | head -n 1)"
if [ -z "${BUILT_ISO}" ]; then
  echo "Error: Build finished but no .iso file was found in ${OS_DIR}." >&2
  exit 1
fi

mv -f "${BUILT_ISO}" "${DIST_DIR}/${ISO_NAME}"
sha256sum "${DIST_DIR}/${ISO_NAME}" > "${DIST_DIR}/${ISO_NAME}.sha256"

echo "============================================================"
echo " SUCCESS! Bootable Specter OS ISO ready:"
echo "   ${DIST_DIR}/${ISO_NAME}"
echo " Flash it to a USB drive with Rufus, Ventoy, or balenaEtcher."
echo "============================================================"
