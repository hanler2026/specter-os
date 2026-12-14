"""Spectre Store — Unified Application Catalog & One-Click Installer for Spectre OS."""

from __future__ import annotations

import shutil
import subprocess
from typing import Any

CATALOG: list[dict[str, Any]] = [
    {
        "id": "spectre-studio",
        "name": "Spectre Studio",
        "category": "AI Tools",
        "compat": "Native Spectre",
        "verified": True,
        "version": "2.5.1",
        "description": "Autonomous coding IDE & multi-agent engineering harness powered by OpenCode and Spectre AI.",
        "check_bin": "specter-studio",
        "install_cmd": None,
        "featured": True,
    },
    {
        "id": "wall-street-edge",
        "name": "Wall Street Edge — Black Mamba",
        "category": "Productivity",
        "compat": "Native Spectre",
        "verified": True,
        "version": "2.0.0",
        "description": "Gold & Forex Market Brain with Deriv/Exness/MT5 bridge and AI Trade Co-Pilot.",
        "check_bin": "specter-ai",
        "install_cmd": None,
        "featured": True,
    },
    {
        "id": "vscode",
        "name": "Visual Studio Code",
        "category": "Developer",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Code editor redefined and optimized for building modern web and cloud applications.",
        "check_flatpak": "com.visualstudio.code",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "com.visualstudio.code"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "com.visualstudio.code"],
        "featured": True,
    },
    {
        "id": "firefox",
        "name": "Mozilla Firefox",
        "category": "Productivity",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Fast, private, open-source web browser.",
        "check_flatpak": "org.mozilla.firefox",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "org.mozilla.firefox"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "org.mozilla.firefox"],
        "featured": True,
    },
    {
        "id": "vlc",
        "name": "VLC Media Player",
        "category": "Media",
        "compat": "Native Spectre",
        "verified": True,
        "version": "3.x",
        "description": "Plays almost every video and audio format out of the box.",
        "check_bin": "vlc",
        "install_cmd": ["pkexec", "apt-get", "install", "-y", "vlc"],
        "featured": True,
    },
    {
        "id": "gimp",
        "name": "GIMP Studio",
        "category": "Creative",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Professional image manipulation, photo retouching, and graphic design.",
        "check_bin": "gimp",
        "install_cmd": ["pkexec", "apt-get", "install", "-y", "gimp"],
        "featured": False,
    },
    {
        "id": "blender",
        "name": "Blender 3D",
        "category": "Creative",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "3D modeling, animation, rendering, and video editing suite.",
        "check_flatpak": "org.blender.Blender",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "org.blender.Blender"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "org.blender.Blender"],
        "featured": False,
    },
    {
        "id": "obs-studio",
        "name": "OBS Studio",
        "category": "Creative",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Screen recording and live streaming studio.",
        "check_flatpak": "com.obsproject.Studio",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "com.obsproject.Studio"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "com.obsproject.Studio"],
        "featured": False,
    },
    {
        "id": "spotify",
        "name": "Spotify",
        "category": "Media",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Music, podcasts, and curated playlists.",
        "check_flatpak": "com.spotify.Client",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "com.spotify.Client"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "com.spotify.Client"],
        "featured": True,
    },
    {
        "id": "bottles",
        "name": "Bottles (Windows App Manager)",
        "category": "Windows Apps",
        "compat": "Windows",
        "verified": True,
        "version": "Latest",
        "description": "Run and manage Windows .exe software and PC games in isolated Wine environments.",
        "check_flatpak": "com.usebottles.bottles",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "com.usebottles.bottles"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "com.usebottles.bottles"],
        "featured": False,
    },
    {
        "id": "steam",
        "name": "Steam (Proton Gaming)",
        "category": "Games",
        "compat": "Windows",
        "verified": True,
        "version": "Latest",
        "description": "Play thousands of native Linux and Windows PC games via Valve Proton.",
        "check_flatpak": "com.valvesoftware.Steam",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "com.valvesoftware.Steam"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "com.valvesoftware.Steam"],
        "featured": False,
    },
    {
        "id": "waydroid-android",
        "name": "Waydroid (experimental runtime)",
        "category": "Android Apps",
        "compat": "Android",
        "verified": False,
        "version": "Optional",
        "description": "Experimental Android container. Requires Wayland, suitable kernel Binder support, and APKs built for the host CPU architecture; not included in the base image.",
        "check_bin": "waydroid",
        "install_cmd": ["specter-app", "android", "init"],
        "featured": True,
    },
    {
        "id": "libreoffice",
        "name": "LibreOffice Suite",
        "category": "Productivity",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Full office suite for documents, spreadsheets, and presentations.",
        "check_flatpak": "org.libreoffice.LibreOffice",
        "install_cmd": ["flatpak", "install", "-y", "flathub", "org.libreoffice.LibreOffice"],
        "uninstall_cmd": ["flatpak", "uninstall", "-y", "org.libreoffice.LibreOffice"],
        "featured": False,
    },
    {
        "id": "qbittorrent",
        "name": "qBittorrent",
        "category": "Utilities",
        "compat": "Native Spectre",
        "verified": True,
        "version": "Latest",
        "description": "Fast, lightweight, ad-free BitTorrent client.",
        "check_bin": "qbittorrent",
        "install_cmd": ["pkexec", "apt-get", "install", "-y", "qbittorrent"],
        "featured": False,
    },
]


def _installed_flatpaks() -> set[str]:
    if not shutil.which("flatpak"):
        return set()
    try:
        res = subprocess.run(["flatpak", "list", "--app", "--columns=application"], capture_output=True, text=True, timeout=6)
        return {line.strip() for line in res.stdout.splitlines() if line.strip()}
    except Exception:
        return set()


def get_store_catalog(category: str = "All", query: str = "") -> dict[str, Any]:
    fp_set = _installed_flatpaks()
    q = query.strip().lower()
    items = []
    for app in CATALOG:
        installed = False
        if app.get("check_bin") and shutil.which(app["check_bin"]):
            installed = True
        elif app.get("check_flatpak") and app["check_flatpak"] in fp_set:
            installed = True

        if category not in ("All", "Home", "Library") and app["category"] != category:
            continue
        if category == "Library" and not installed:
            continue
        if q and q not in app["name"].lower() and q not in app["description"].lower() and q not in app["category"].lower():
            continue

        items.append({**app, "installed": installed})

    categories = ["All", "AI Tools", "Android Apps", "Windows Apps", "Developer", "Productivity", "Creative", "Games", "Media", "Utilities", "Library"]
    return {"apps": items, "categories": categories}


def install_store_app(app_id: str) -> dict[str, Any]:
    app = next((a for a in CATALOG if a["id"] == app_id), None)
    if not app:
        return {"ok": False, "error": f"Unknown app: {app_id}"}
    cmd = app.get("install_cmd")
    if not cmd:
        return {"ok": True, "message": f"{app['name']} is built directly into Spectre OS."}
    if not shutil.which(cmd[0]):
        return {"ok": False, "error": f"Installer '{cmd[0]}' is available when running on Spectre OS Linux."}
    try:
        subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return {"ok": True, "message": f"Installing {app['name']} in the background..."}
    except Exception as exc:
        return {"ok": False, "error": str(exc)}


def update_all_apps() -> dict[str, Any]:
    if not shutil.which("flatpak"):
        return {"ok": False, "error": "System updates run on Spectre OS Linux."}
    subprocess.Popen(["flatpak", "update", "-y"], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return {"ok": True, "message": "Checking and applying Spectre Store updates in the background..."}
