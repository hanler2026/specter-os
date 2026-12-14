#!/usr/bin/env python3
"""Specter Bridge — Universal App Runner for Specter OS.

Routes .apk (Android/Waydroid), .exe/.msi (Windows/Wine), .AppImage, .deb,
Flatpak, and Web/PWA applications through one clean CLI & file-association handler.
"""

from __future__ import annotations

import argparse
import os
import platform
import shutil
import subprocess
import sys
from pathlib import Path

WINE_PREFIX = Path.home() / ".local" / "share" / "specter-bridge" / "wineprefix"
PWA_DIR = Path.home() / ".local" / "share" / "applications"


def _privileged_command(command: list[str]) -> list[str]:
    """Ask PolicyKit for a one-shot privilege instead of using passwordless sudo."""
    pkexec = shutil.which("pkexec")
    if pkexec:
        return [pkexec, *command]
    sudo = shutil.which("sudo")
    if sudo:
        return [sudo, *command]
    return command


def _run(cmd: list[str], env: dict[str, str] | None = None) -> int:
    print(f"[specter-bridge] Running: {' '.join(cmd)}")
    try:
        return subprocess.run(cmd, env=env).returncode
    except FileNotFoundError:
        print(f"[specter-bridge] Command not found: {cmd[0]}", file=sys.stderr)
        return 127


def cmd_status(_args: argparse.Namespace) -> int:
    print("=== Specter App Runtime Status ===")
    print(f"Host OS       : {platform.system()} ({platform.machine()})")
    print(f"Android APKs  : {'Waydroid installed; app support varies' if shutil.which('waydroid') else 'Waydroid not installed (experimental)'}")
    print(f"Windows apps  : {'Wine installed; app support varies' if (shutil.which('wine') or shutil.which('wine64')) else 'Wine not installed'}")
    print(f"Linux Flatpak : {'Flatpak installed' if shutil.which('flatpak') else 'Flatpak not installed'}")
    print(f"macOS apps    : {'Darling installed; experimental' if shutil.which('darling') else 'Darling not installed; experimental'}")
    print("Web apps      : Browser/PWA support is separate from Apple app compatibility")
    return 0


def _ensure_waydroid_ready() -> bool:
    if not shutil.which("waydroid"):
        print("Error: Waydroid is not installed on this system.", file=sys.stderr)
        return False
    cfg_file = Path("/var/lib/waydroid/waydroid.cfg")
    if not cfg_file.exists():
        print("[specter-bridge] First-time Android setup: downloading Waydroid Android image (requires internet)...")
        rc = _run(_privileged_command(["waydroid", "init", "-s", "GAPPS", "-f"]))
        if rc != 0:
            print("[specter-bridge] Retrying with VANILLA Android image...")
            rc = _run(_privileged_command(["waydroid", "init", "-s", "VANILLA", "-f"]))
        if rc != 0:
            print("Hint: Connect to Wi-Fi first, then run `sudo waydroid init -s VANILLA`.", file=sys.stderr)
            return False
    _run(_privileged_command(["systemctl", "start", "waydroid-container"]))
    # Ensure Waydroid user session is running before installing APKs
    st = subprocess.run(["waydroid", "status"], capture_output=True, text=True)
    if "Session:\tRUNNING" not in st.stdout:
        print("[specter-bridge] Starting Android session...")
        subprocess.Popen(["waydroid", "session", "start"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        import time
        for _ in range(15):
            time.sleep(1)
            chk = subprocess.run(["waydroid", "status"], capture_output=True, text=True)
            if "Session:\tRUNNING" in chk.stdout:
                break
    # Enable native laptop multi-window mode (each APK opens as its own desktop window, not an emulator)
    # and seamless mouse/clipboard integration with Linux & Windows apps
    subprocess.run(["waydroid", "prop", "set", "persist.waydroid.multi_windows", "true"], capture_output=True)
    subprocess.run(["waydroid", "prop", "set", "persist.waydroid.cursor_on_subsurface", "true"], capture_output=True)
    return True


def handle_apk(path: Path) -> int:
    if not _ensure_waydroid_ready():
        return 1
    print(f"[specter-bridge] Installing Android APK via Waydroid: {path.name}")
    rc = _run(["waydroid", "app", "install", str(path)])
    if rc == 0:
        print("[specter-bridge] APK installed! Launching Waydroid UI...")
        _run(["waydroid", "show-full-ui"])
    return rc


def handle_windows(path: Path) -> int:
    wine_bin = shutil.which("wine") or shutil.which("wine64")
    if not wine_bin:
        print("Error: Wine is not installed on this system.", file=sys.stderr)
        return 1
    WINE_PREFIX.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env["WINEPREFIX"] = str(WINE_PREFIX)
    env["WINEDEBUG"] = "-all"
    if not (WINE_PREFIX / "system.reg").exists():
        print("[specter-bridge] Initializing Specter Windows compatibility layer (first run)...")
        _run(["wineboot", "--init"], env=env)
    if path.suffix.lower() == ".msi":
        return _run([wine_bin, "msiexec", "/i", str(path)], env=env)
    return _run([wine_bin, str(path)], env=env)


def handle_appimage(path: Path) -> int:
    if os.name != "nt":
        os.chmod(path, path.stat().st_mode | 0o111)
    return _run([str(path)])


def handle_deb(path: Path) -> int:
    return _run(_privileged_command(["apt-get", "install", "-y", str(path)]))


def cmd_open(args: argparse.Namespace) -> int:
    target = Path(args.file).expanduser().resolve()
    if not target.exists():
        print(f"Error: File not found: {target}", file=sys.stderr)
        return 1
    ext = target.suffix.lower()
    if ext == ".apk":
        return handle_apk(target)
    if ext in (".exe", ".msi"):
        return handle_windows(target)
    if ext == ".appimage":
        return handle_appimage(target)
    if ext == ".deb":
        return handle_deb(target)
    if ext == ".flatpakref":
        return _run(["flatpak", "install", "-y", str(target)])
    print(f"Unsupported extension '{ext}'. Supported: .apk, .exe, .msi, .AppImage, .deb, .flatpakref")
    return 1


def cmd_android(args: argparse.Namespace) -> int:
    if args.action == "init":
        return 0 if _ensure_waydroid_ready() else 1
    if args.action == "launch":
        if not _ensure_waydroid_ready():
            return 1
        return _run(["waydroid", "show-full-ui"])
    if args.action == "list":
        return _run(["waydroid", "app", "list"])
    return 1


def cmd_pwa(args: argparse.Namespace) -> int:
    browser = (
        shutil.which("chromium")
        or shutil.which("google-chrome")
        or shutil.which("brave-browser")
        or shutil.which("firefox")
    )
    if not browser:
        print("Warning: No supported browser found in PATH; writing desktop entry using xdg-open.")
        exec_cmd = f"xdg-open {args.url}"
    elif "firefox" in browser:
        exec_cmd = f"{browser} --new-window {args.url}"
    else:
        exec_cmd = f"{browser} --app={args.url}"

    slug = "".join(c.lower() if c.isalnum() else "-" for c in args.name).strip("-")
    PWA_DIR.mkdir(parents=True, exist_ok=True)
    desktop_file = PWA_DIR / f"specter-pwa-{slug}.desktop"
    desktop_file.write_text(
        "\n".join(
            [
                "[Desktop Entry]",
                "Version=1.0",
                "Type=Application",
                f"Name={args.name}",
                f"Comment=Specter Web App ({args.url})",
                f"Exec={exec_cmd}",
                "Icon=web-browser",
                "Terminal=false",
                "Categories=Network;WebBrowser;SpecterApp;",
                "",
            ]
        ),
        encoding="utf-8",
    )
    print(f"Created native dock launcher: {desktop_file}")
    return 0


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="specter-app", description="Specter OS Universal App Bridge")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("status", help="Show installed universal app runtimes")

    p_open = sub.add_parser("open", aliases=["install", "run"], help="Run or install .apk, .exe, .msi, .AppImage, .deb")
    p_open.add_argument("file", help="Path to application package")

    p_android = sub.add_parser("android", help="Manage Android (Waydroid) subsystem")
    p_android.add_argument("action", choices=["init", "launch", "list"])

    p_pwa = sub.add_parser("pwa", help="Create a standalone desktop app from a URL (e.g. WhatsApp Web)")
    p_pwa.add_argument("name", help="App display name")
    p_pwa.add_argument("url", help="Target URL")

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.command == "status":
        return cmd_status(args)
    if args.command in ("open", "install", "run"):
        return cmd_open(args)
    if args.command == "android":
        return cmd_android(args)
    if args.command == "pwa":
        return cmd_pwa(args)
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
