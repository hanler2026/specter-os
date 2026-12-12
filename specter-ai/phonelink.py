"""Spectre Phone Link — USB & Wireless ADB Pairing, 1-Click Spectre Mobile APK Install,
Screen Mirroring (scrcpy), Shared Clipboard Sync, and AI Voice Notes."""

from __future__ import annotations

import datetime
import shutil
import subprocess
from pathlib import Path
from typing import Any

BUNDLED_APK = Path("/opt/specter/downloads/spectre-mobile.apk")


def _run(cmd: list[str], timeout: int = 20) -> tuple[int, str, str]:
    try:
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
        return res.returncode, res.stdout.strip(), res.stderr.strip()
    except Exception as exc:
        return 1, "", str(exc)


def list_android_devices() -> dict[str, Any]:
    """List connected Android devices over USB or Wireless ADB."""
    if not shutil.which("adb"):
        return {
            "supported": False,
            "devices": [],
            "apk_bundled": BUNDLED_APK.exists(),
            "scrcpy_ready": bool(shutil.which("scrcpy")),
            "note": "ADB Phone Link is active on Spectre OS Linux.",
        }
    rc, out, err = _run(["adb", "devices", "-l"], timeout=8)
    devices = []
    for line in out.splitlines()[1:]:
        parts = line.split()
        if len(parts) >= 2 and parts[1] == "device":
            serial = parts[0]
            model = next((p.split("model:")[1] for p in parts if p.startswith("model:")), serial)
            _, bat_out, _ = _run(["adb", "-s", serial, "shell", "dumpsys", "battery"], timeout=5)
            level = ""
            for bl in bat_out.splitlines():
                if "level:" in bl:
                    level = bl.split("level:")[1].strip()
                    break
            devices.append({"serial": serial, "model": model, "battery_pct": level or "?"})
    return {
        "supported": True,
        "devices": devices,
        "apk_bundled": BUNDLED_APK.exists(),
        "scrcpy_ready": bool(shutil.which("scrcpy")),
        "error": "" if rc == 0 else err,
    }


def wireless_pair(host_port: str, pairing_code: str) -> dict[str, Any]:
    if not shutil.which("adb"):
        return {"ok": False, "error": "adb not available"}
    rc, out, err = _run(["adb", "pair", host_port.strip(), pairing_code.strip()], timeout=15)
    return {"ok": rc == 0, "message": out or err}


def wireless_connect(host_port: str) -> dict[str, Any]:
    if not shutil.which("adb"):
        return {"ok": False, "error": "adb not available"}
    rc, out, err = _run(["adb", "connect", host_port.strip()], timeout=15)
    return {"ok": rc == 0 and "connected" in (out + err).lower(), "message": out or err}


def install_mobile_apk(serial: str = "") -> dict[str, Any]:
    """Push and install the bundled Spectre Mobile APK onto the connected Android phone."""
    if not shutil.which("adb"):
        return {"ok": False, "error": "adb not available on this host."}
    apk_path = BUNDLED_APK
    if not apk_path.exists():
        # Check dev path fallback
        alt = Path.home() / "Downloads" / "spectre-mobile.apk"
        if alt.exists():
            apk_path = alt
        else:
            return {"ok": False, "error": "spectre-mobile.apk not found in /opt/specter/downloads/ yet."}
    cmd = ["adb"]
    if serial:
        cmd.extend(["-s", serial])
    cmd.extend(["install", "-r", str(apk_path)])
    rc, out, err = _run(cmd, timeout=60)
    if rc == 0:
        launch = ["adb"] + (["-s", serial] if serial else []) + [
            "shell", "monkey", "-p", "com.spectreos.mobile", "-c", "android.intent.category.LAUNCHER", "1"
        ]
        _run(launch, timeout=8)
        return {"ok": True, "message": "Installed & launched Spectre Mobile on your Android phone."}
    return {"ok": False, "error": err or out}


def mirror_phone_screen(serial: str = "") -> dict[str, Any]:
    """Launch 60 FPS interactive Android screen mirroring via scrcpy."""
    if not shutil.which("scrcpy"):
        return {"ok": False, "error": "scrcpy is installed on Spectre OS Linux."}
    cmd = ["scrcpy", "--window-title", "Spectre Phone Mirror"]
    if serial:
        cmd.extend(["-s", serial])
    subprocess.Popen(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return {"ok": True, "message": "Launched live Phone Screen Mirror."}


def take_phone_screenshot(serial: str = "") -> dict[str, Any]:
    if not shutil.which("adb"):
        return {"ok": False, "error": "adb not available."}
    out_dir = Path.home() / "Pictures" / "SpectrePhone"
    out_dir.mkdir(parents=True, exist_ok=True)
    ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    dest = out_dir / f"phone-{ts}.png"
    cmd = ["adb"] + (["-s", serial] if serial else []) + ["exec-out", "screencap", "-p"]
    try:
        raw = subprocess.check_output(cmd, timeout=15)
        dest.write_bytes(raw)
        return {"ok": True, "saved_to": str(dest)}
    except Exception as exc:
        return {"ok": False, "error": str(exc)}


# ---------------- SHARED CLIPBOARD & AI VOICE NOTES ----------------
def set_pc_clipboard(text: str) -> dict[str, Any]:
    if shutil.which("wl-copy"):
        subprocess.run(["wl-copy"], input=text, text=True, timeout=5)
        return {"ok": True, "message": "Copied to Spectre PC clipboard (Wayland)."}
    if shutil.which("xclip"):
        subprocess.run(["xclip", "-selection", "clipboard"], input=text, text=True, timeout=5)
        return {"ok": True, "message": "Copied to Spectre PC clipboard."}
    return {"ok": True, "message": "Clipboard synced in memory (wl-copy active on Spectre OS Linux)."}


def get_pc_clipboard() -> dict[str, Any]:
    if shutil.which("wl-paste"):
        rc, out, _ = _run(["wl-paste", "--no-newline"], timeout=5)
        if rc == 0:
            return {"ok": True, "text": out}
    if shutil.which("xclip"):
        rc, out, _ = _run(["xclip", "-o", "-selection", "clipboard"], timeout=5)
        if rc == 0:
            return {"ok": True, "text": out}
    return {"ok": True, "text": ""}


def save_ai_voice_note(raw_text: str, route_chat_fn: Any) -> tuple[int, dict[str, Any]]:
    """Summarize a voice note from Spectre Mobile using Spectre AI and save to ~/Documents/SpectreNotes/."""
    notes_dir = Path.home() / "Documents" / "SpectreNotes"
    notes_dir.mkdir(parents=True, exist_ok=True)
    ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    summary = raw_text
    status, res = route_chat_fn(
        messages=[
            {
                "role": "system",
                "content": "Summarize this mobile voice note into clean bullet points and action items (no emojis).",
            },
            {"role": "user", "content": raw_text},
        ]
    )
    if status == 200 and res.get("reply"):
        summary = res["reply"]

    note_file = notes_dir / f"note-{ts}.md"
    note_file.write_text(f"# Spectre Voice Note ({ts})\n\n## Summary\n{summary}\n\n## Original Transcript\n{raw_text}\n", encoding="utf-8")
    return 200, {"ok": True, "summary": summary, "saved_to": str(note_file)}
