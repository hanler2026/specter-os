#!/usr/bin/env python3
"""Compatibility entry point for the native Specter application launcher."""

from __future__ import annotations

import os
import shutil
import sys


def main() -> int:
    launcher = shutil.which("specter-launcher") or "/usr/local/bin/specter-launcher"
    os.execv(launcher, [launcher, *sys.argv[1:]])
    return 127


if __name__ == "__main__":
    raise SystemExit(main())
