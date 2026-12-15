"""Linux desktop integrations used by Specter OS services."""

from __future__ import annotations

import json
import os
import platform
import shutil
import subprocess
from pathlib import Path
from typing import Any

from version import get_version


WALLPAPER_DIR = Path("/usr/share/backgrounds/spectre")
WALLPAPER_NAMES = {"spectre-mountain-gold.jpg", "spectre-gold-waves.jpg"}


def _run(cmd: list[str], timeout: int = 12) -> tuple[int, str, str]:
    try:
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        return res.returncode, res.stdout.strip(), res.stderr.strip()
    except Exception as exc:
        return 1, "", str(exc)


def get_system_overview() -> dict[str, Any]:
    """Return lightweight hardware, OS, battery, and storage summary."""
    disk = shutil.disk_usage(Path.home())
    battery = None
    bat_cap = Path("/sys/class/power_supply/BAT0/capacity")
    if not bat_cap.exists():
        bat_cap = Path("/sys/class/power_supply/BAT1/capacity")
    if bat_cap.exists():
        try:
            battery = int(bat_cap.read_text().strip())
        except Exception:
            battery = None

    return {
        "os": f"Specter OS {get_version()}",
        "kernel": platform.release(),
        "arch": platform.machine(),
        "host": platform.node(),
        "disk_free_gb": round(disk.free / (1024**3), 1),
        "disk_total_gb": round(disk.total / (1024**3), 1),
        "battery_pct": battery,
        "is_linux": platform.system() == "Linux",
    }


# ---------------- WI-FI ----------------
def wifi_scan() -> dict[str, Any]:
    if not shutil.which("nmcli"):
        return {"supported": False, "enabled": False, "networks": [], "note": "Wi-Fi control available on Specter OS."}

    _, radio_out, _ = _run(["nmcli", "radio", "wifi"])
    enabled = radio_out.strip().lower() == "enabled"
    if not enabled:
        return {"supported": True, "enabled": False, "networks": []}

    _run(["nmcli", "device", "wifi", "rescan"], timeout=8)
    rc, out, err = _run(
        ["nmcli", "-t", "-f", "ACTIVE,SSID,SIGNAL,SECURITY", "device", "wifi", "list"],
        timeout=10,
    )
    if rc != 0:
        return {"supported": True, "enabled": enabled, "networks": [], "error": err}

    seen: set[str] = set()
    networks = []
    for line in out.splitlines():
        parts = line.split(":")
        if len(parts) < 4:
            continue
        active, ssid, signal, security = parts[0], parts[1].strip(), parts[2], parts[3]
        if not ssid or ssid in seen:
            continue
        seen.add(ssid)
        networks.append(
            {
                "active": active == "yes",
                "ssid": ssid,
                "signal": int(signal) if signal.isdigit() else 0,
                "security": security or "Open",
            }
        )
    networks.sort(key=lambda n: (not n["active"], -n["signal"]))
    return {"supported": True, "enabled": True, "networks": networks}


def wifi_connect(ssid: str, password: str = "") -> dict[str, Any]:
    if not shutil.which("nmcli"):
        return {"ok": False, "error": "nmcli not available"}
    cmd = ["nmcli", "device", "wifi", "connect", ssid]
    if password:
        cmd.extend(["password", password])
    rc, out, err = _run(cmd, timeout=25)
    return {"ok": rc == 0, "message": out or err}


def wifi_toggle(enable: bool) -> dict[str, Any]:
    if not shutil.which("nmcli"):
        return {"ok": False, "error": "nmcli not available"}
    rc, out, err = _run(["nmcli", "radio", "wifi", "on" if enable else "off"])
    return {"ok": rc == 0, "enabled": enable, "message": out or err}


# ---------------- BLUETOOTH ----------------
def bluetooth_status() -> dict[str, Any]:
    if not shutil.which("bluetoothctl"):
        return {"supported": False, "powered": False, "devices": []}
    rc, out, _ = _run(["bluetoothctl", "show"], timeout=5)
    powered = "Powered: yes" in out
    _, dev_out, _ = _run(["bluetoothctl", "devices"], timeout=5)
    devices = []
    for line in dev_out.splitlines():
        if line.startswith("Device "):
            parts = line.split(" ", 2)
            if len(parts) == 3:
                devices.append({"mac": parts[1], "name": parts[2]})
    return {"supported": rc == 0, "powered": powered, "devices": devices}


def bluetooth_toggle(enable: bool) -> dict[str, Any]:
    if not shutil.which("bluetoothctl"):
        return {"ok": False, "error": "bluetoothctl not available"}
    rc, out, err = _run(["bluetoothctl", "power", "on" if enable else "off"], timeout=8)
    return {"ok": rc == 0, "powered": enable, "message": out or err}


# ---------------- AUDIO (UP TO 150% BOOST) ----------------
def audio_status() -> dict[str, Any]:
    if shutil.which("wpctl"):
        rc, out, _ = _run(["wpctl", "get-volume", "@DEFAULT_AUDIO_SINK@"])
        if rc == 0 and "Volume:" in out:
            try:
                val = float(out.split("Volume:")[1].strip().split()[0])
                return {"supported": True, "volume_pct": round(val * 100), "muted": "[MUTED]" in out}
            except Exception:
                pass
    return {"supported": False, "volume_pct": 90, "muted": False}


def audio_set(volume_pct: int | None = None, mute: bool | None = None) -> dict[str, Any]:
    if not shutil.which("wpctl"):
        return {"ok": False, "error": "wpctl not available"}
    if mute is not None:
        rc, out, err = _run(["wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "1" if mute else "0"])
        if rc != 0:
            return {"ok": False, "error": err or out or "Could not update the audio mute state."}
    if volume_pct is not None:
        clamped = max(0, min(150, int(volume_pct)))
        rc, out, err = _run(["wpctl", "set-volume", "-l", "1.5", "@DEFAULT_AUDIO_SINK@", f"{clamped}%"])
        if rc != 0:
            return {"ok": False, "error": err or out or "Could not update the audio volume."}
    return {"ok": True, **audio_status()}


# ---------------- TRACKPAD & PERSONALIZATION ----------------
def toggle_trackpad(tap_to_click: bool | None = None, natural_scroll: bool | None = None) -> dict[str, Any]:
    del tap_to_click, natural_scroll
    return {
        "ok": False,
        "error": "Touchpad controls are not connected to Specter Settings yet.",
    }


# ---------------- POWER (SLEEP / HIBERNATE / LOCK / RESTART / SHUTDOWN) ----------------
def power_action(action: str) -> dict[str, Any]:
    if platform.system() != "Linux":
        return {"ok": False, "error": f"Power action '{action}' is only active on Specter OS Linux."}
    if action == "lock":
        locker = shutil.which("specter-lock") or shutil.which("swaylock")
        if not locker:
            return {"ok": False, "error": "The Specter screen locker is not installed."}
        try:
            subprocess.Popen([locker], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        except OSError as error:
            return {"ok": False, "error": f"Could not lock this session: {error}"}
        return {
            "ok": True,
            "message": "Screen locked. Enter your device password to return.",
        }

    mapping = {
        "sleep": ["systemctl", "suspend"],
        "hibernate": ["systemctl", "hibernate"],
        "restart": ["systemctl", "reboot"],
        "shutdown": ["systemctl", "poweroff"],
    }
    cmd = mapping.get(action)
    if not cmd:
        return {"ok": False, "error": f"Unknown power action: {action}"}
    rc, out, err = _run(cmd, timeout=10)
    return {"ok": rc == 0, "message": out or err or f"Executed {action}"}


def toggle_desktop_icons(show: bool) -> dict[str, Any]:
    del show
    return {"ok": False, "error": "Desktop icon controls are not available in this Specter session."}


def set_wallpaper(wallpaper_path: str) -> dict[str, Any]:
    name = Path(wallpaper_path.replace("\\", "/")).name
    if name not in WALLPAPER_NAMES:
        return {"ok": False, "error": "Choose one of the bundled Specter wallpapers."}

    wallpaper_file = WALLPAPER_DIR / name
    if platform.system() == "Linux" and not wallpaper_file.is_file():
        return {"ok": False, "error": "The selected Specter wallpaper is missing from this image."}

    applied = False
    if platform.system() == "Linux":
        applied = True  # Specter Shell watches this per-user preference and updates its wallpaper surface.

    config_dir = Path.home() / ".config" / "specter-ai"
    config_dir.mkdir(parents=True, exist_ok=True)
    prefs_path = config_dir / "desktop.json"
    try:
        prefs = json.loads(prefs_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        prefs = {}
    prefs["wallpaper"] = name
    prefs_path.write_text(json.dumps(prefs, indent=2), encoding="utf-8")
    if os.name != "nt":
        try:
            os.chmod(prefs_path, 0o600)
        except OSError:
            pass
    return {
        "ok": True,
        "wallpaper": f"/assets/{name}",
        "applied": applied,
        "message": "Wallpaper saved. Specter Shell will apply it." if applied else "Wallpaper preference saved for the next Specter session.",
    }


def get_desktop_preferences() -> dict[str, str]:
    prefs_path = Path.home() / ".config" / "specter-ai" / "desktop.json"
    try:
        prefs = json.loads(prefs_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        prefs = {}
    name = str(prefs.get("wallpaper", "spectre-mountain-gold.jpg"))
    if name not in {"spectre-mountain-gold.jpg", "spectre-gold-waves.jpg"}:
        name = "spectre-mountain-gold.jpg"
    return {"wallpaper": f"/assets/{name}"}


def launch_system_tool(tool: str) -> dict[str, Any]:
    """Launch Specter apps or the available native device-control tools."""
    tools = {
        "task_manager": ["foot", "-e", "top"],
        "desktop_settings": ["specter-settings"],
        "files": ["specter-files"],
        "audio_mixer": ["pavucontrol"],
        "bluetooth_manager": ["blueman-manager"],
        "specter_studio_ide": ["/usr/local/bin/specter-studio", "gui"],
        "specter_studio_web": ["/usr/local/bin/specter-studio", "web"],
        "specter_studio_cli": ["/usr/local/bin/specter-studio", "cli"],
    }
    cmd = tools.get(tool)
    if not cmd or not shutil.which(cmd[0]):
        return {"ok": False, "error": f"Tool '{tool}' not installed on this host."}
    subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return {"ok": True, "launched": tool}
