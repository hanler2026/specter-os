#!/usr/bin/env bash
set -euo pipefail

# Specter OS Bootable ISO Builder (Debian live-build)
# Produces a hybrid UEFI + BIOS live ISO prototype. Installation is not yet validated.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OS_DIR="${ROOT_DIR}/os"
DIST_DIR="${ROOT_DIR}/dist"
VERSION="$(cat "${ROOT_DIR}/VERSION" | tr -d '[:space:]')"
SUITE="${SPECTER_SUITE:-trixie}"
ISO_NAME="specter-os-${VERSION}-amd64.iso"

if [ "${SUITE}" != "trixie" ]; then
  echo "Error: this prototype is configured and reviewed only for Debian Trixie." >&2
  exit 2
fi

if [ "$(id -u)" -ne 0 ]; then
  echo "Error: os/build.sh must be run as root (use: sudo ./os/build.sh)" >&2
  exit 1
fi

for required_command in lb debootstrap mksquashfs xorriso mkfs.vfat; do
  if ! command -v "${required_command}" >/dev/null 2>&1; then
    echo "Error: required build tool '${required_command}' is missing." >&2
    echo "Install the live-build prerequisites listed in README.md and retry." >&2
    exit 1
  fi
done

if [ ! -e /usr/share/syslinux/isolinux.bin ] && ! dpkg-query -W -f='${Status}' isolinux 2>/dev/null | grep -q 'install ok installed'; then
  echo "Error: isolinux/syslinux boot files are missing. Install the live-build prerequisites listed in README.md." >&2
  exit 1
fi

echo "============================================================"
echo " Building Specter OS ${VERSION} (Base: Debian ${SUITE})"
echo "============================================================"

# Stage Specter OS custom software into the chroot overlay
OPT_SPECTER="${OS_DIR}/config/includes.chroot/opt/specter"
rm -rf "${OPT_SPECTER}"
mkdir -p "${OPT_SPECTER}"
mkdir -p "${OS_DIR}/config/includes.chroot/etc/specter"
install -m 0644 "${ROOT_DIR}/VERSION" "${OS_DIR}/config/includes.chroot/etc/specter/version"
cp -r "${ROOT_DIR}/specter-ai" "${OPT_SPECTER}/specter-ai"
cp -r "${ROOT_DIR}/specter-bridge" "${OPT_SPECTER}/specter-bridge"
cp -r "${ROOT_DIR}/specter-ui" "${OPT_SPECTER}/specter-ui"
cp -r "${ROOT_DIR}/specter-studio" "${OPT_SPECTER}/specter-studio"
cp -r "${ROOT_DIR}/wall-street-edge" "${OPT_SPECTER}/wall-street-edge"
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
  --mirror-bootstrap "https://deb.debian.org/debian/" \
  --mirror-chroot "https://deb.debian.org/debian/" \
  --mirror-binary "https://deb.debian.org/debian/" \
  --mirror-chroot-security "https://security.debian.org/debian-security/" \
  --mirror-binary-security "https://security.debian.org/debian-security/" \
  --debian-installer none \
  --binary-images iso-hybrid \
  --bootloaders "grub-efi,syslinux" \
  --bootappend-live "boot=live components quiet splash noautologin username=specter user-fullname=Specter_User hostname=specter-os persistence" \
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
(cd "${DIST_DIR}" && sha256sum "${ISO_NAME}" > "${ISO_NAME}.sha256")

echo "============================================================"
echo " SUCCESS! Bootable Specter OS ISO ready:"
echo "   ${DIST_DIR}/${ISO_NAME}"
echo " Flash it to a USB drive with Rufus, Ventoy, or balenaEtcher."
echo "============================================================"
