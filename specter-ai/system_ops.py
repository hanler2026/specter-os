"""Real OS Settings & Hardware Controls for Specter OS (Wi-Fi, Bluetooth, Sound, Power, Trackpad)."""

from __future__ import annotations

import os
import platform
import shutil
import subprocess
from pathlib import Path
from typing import Any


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
        "os": "Specter OS 0.2 (Developer & Student Edition)",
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
        _run(["wpctl", "set-mute", "@DEFAULT_AUDIO_SINK@", "1" if mute else "0"])
    if volume_pct is not None:
        clamped = max(0, min(150, int(volume_pct)))
        _run(["wpctl", "set-volume", "-l", "1.5", "@DEFAULT_AUDIO_SINK@", f"{clamped}%"])
    return {"ok": True, **audio_status()}


# ---------------- TRACKPAD & PERSONALIZATION ----------------
def toggle_trackpad(tap_to_click: bool | None = None, natural_scroll: bool | None = None) -> dict[str, Any]:
    if not shutil.which("gsettings"):
        return {"ok": False, "error": "gsettings not available"}
    if tap_to_click is not None:
        _run(["gsettings", "set", "org.gnome.desktop.peripherals.touchpad", "tap-to-click", "true" if tap_to_click else "false"])
    if natural_scroll is not None:
        _run(["gsettings", "set", "org.gnome.desktop.peripherals.touchpad", "natural-scroll", "true" if natural_scroll else "false"])
    return {"ok": True}


# ---------------- POWER (SLEEP / HIBERNATE / LOCK / RESTART / SHUTDOWN) ----------------
def power_action(action: str) -> dict[str, Any]:
    if platform.system() != "Linux":
        return {"ok": False, "error": f"Power action '{action}' is only active on Specter OS Linux."}
    mapping = {
        "lock": ["loginctl", "lock-session"],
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
    if not shutil.which("gnome-extensions"):
        return {"ok": False, "error": "gnome-extensions not available on this host."}
    action = "enable" if show else "disable"
    rc, out, err = _run(["gnome-extensions", action, "ding@rastersoft.com"])
    return {"ok": rc == 0, "show": show, "message": out or err or f"Desktop icons {'shown' if show else 'hidden'}."}


def set_wallpaper(wallpaper_path: str) -> dict[str, Any]:
    if not shutil.which("gsettings"):
        return {"ok": False, "error": "gsettings not available on this host."}
    uri = wallpaper_path if wallpaper_path.startswith("file://") else f"file://{wallpaper_path}"
    _run(["gsettings", "set", "org.gnome.desktop.background", "picture-uri", uri])
    _run(["gsettings", "set", "org.gnome.desktop.background", "picture-uri-dark", uri])
    _run(["gsettings", "set", "org.gnome.desktop.screensaver", "picture-uri", uri])
    return {"ok": True, "uri": uri}


def launch_system_tool(tool: str) -> dict[str, Any]:
    """Launch native Specter OS desktop tools (Task Manager, Display/Sound Settings, Files, Media)."""
    tools = {
        "task_manager": ["gnome-system-monitor"],
        "gnome_settings": ["gnome-control-center"],
        "audio_mixer": ["pavucontrol"],
        "bluetooth_manager": ["blueman-manager"],
        "installer": ["calamares"],
        "specter_studio_ide": ["/usr/local/bin/specter-studio", "gui"],
        "specter_studio_web": ["/usr/local/bin/specter-studio", "web"],
        "specter_studio_cli": ["/usr/local/bin/specter-studio", "cli"],
    }
    cmd = tools.get(tool)
    if not cmd or not shutil.which(cmd[0]):
        return {"ok": False, "error": f"Tool '{tool}' not installed on this host."}
    subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return {"ok": True, "launched": tool}
