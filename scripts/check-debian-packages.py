#!/usr/bin/env python3
"""Check Specter's image/build package names against Debian Trixie indexes."""

from __future__ import annotations

import lzma
import re
import sys
from pathlib import Path
from urllib.request import urlopen


SUITE = "trixie"
ROOT = Path(__file__).resolve().parent.parent
INDEXES = (
    ("main", "amd64"),
    ("main", "i386"),  # Wine32 is an optional multiarch component.
    ("contrib", "amd64"),
    ("non-free", "amd64"),
    ("non-free-firmware", "amd64"),
)
BUILDER_PACKAGES = """
live-build debootstrap debian-archive-keyring squashfs-tools xorriso isolinux
syslinux-common syslinux-efi grub-pc-bin grub-efi-amd64-bin mtools dosfstools
curl ca-certificates
""".split()
HOOK_PACKAGES = """
libimobiledevice-utils usbmuxd yt-dlp nmap whois bind9-dnsutils
wine32 fonts-wine winbind cabextract
""".split()


def package_names(component: str, architecture: str) -> set[str]:
    url = (
        f"https://deb.debian.org/debian/dists/{SUITE}/"
        f"{component}/binary-{architecture}/Packages.xz"
    )
    with urlopen(url, timeout=60) as response:
        index = lzma.decompress(response.read())
    return {
        match.decode("ascii")
        for match in re.findall(rb"(?m)^Package: ([^\r\n]+)$", index)
    }


def manifest_packages() -> set[str]:
    packages: set[str] = set()
    with (ROOT / "os/config/package-lists/specter.list.chroot").open(encoding="utf-8") as manifest:
        for line in manifest:
            name = line.split("#", 1)[0].strip()
            if name:
                packages.add(name.split(":", 1)[0])
    return packages


def main() -> int:
    available: set[str] = set()
    try:
        for component, architecture in INDEXES:
            available.update(package_names(component, architecture))
    except Exception as error:
        print(f"Could not read the Debian {SUITE} package indexes: {error}", file=sys.stderr)
        return 2

    requested = manifest_packages() | set(BUILDER_PACKAGES) | set(HOOK_PACKAGES)
    missing = sorted(requested - available)
    if missing:
        print("Packages absent from the configured Debian Trixie indexes:", file=sys.stderr)
        for name in missing:
            print(f"  - {name}", file=sys.stderr)
        return 1

    print(f"Validated {len(requested)} package names against Debian Trixie amd64/i386 indexes.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
