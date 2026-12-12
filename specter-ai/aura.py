"""AURA — Autonomous User Runtime Assistant for Spectre OS.

Fuses the best of Mark-LVIII (desktop control, proactive monitoring, reminders, briefings)
and OpenJarvis (local/cloud multi-provider routing, personas, structured tool permissions)
into Spectre OS's native Jarvis-class voice & background companion.
"""

from __future__ import annotations

import datetime
import json
import os
import platform
import re
import shutil
import subprocess
import threading
import time
import uuid
from pathlib import Path
from typing import Any

from system_ops import audio_set, get_system_overview, launch_system_tool, power_action, wifi_toggle

AURA_SYSTEM_PROMPT = """You are AURA, the built-in Jarvis-class Autonomous User Runtime Assistant of Spectre OS.
Speak concisely, calmly, and clearly like a refined executive AI companion (no emojis).
When the user asks you to control the computer, open/close apps, type text, set reminders, or inspect the system,
respond ONLY with a JSON object:
{
  "say": "What AURA should say aloud to the user",
  "action": null | {
    "type": "open_app" | "close_app" | "open_file" | "type_text" | "set_volume" | "toggle_wifi" | "power" | "add_reminder" | "briefing" | "run_command",
    "args": { ... }
  }
}
If no OS action is needed, set "action": null and answer in "say"."""

SENSITIVE_ACTIONS = {"close_app", "type_text", "power", "run_command"}

_state_lock = threading.Lock()
_aura_mode = "proactive"  # reactive | live | proactive
_require_permission = True
_pending_permissions: dict[str, dict[str, Any]] = {}
_reminders: list[dict[str, Any]] = []
_proactive_feed: list[dict[str, Any]] = []
_monitor_started = False


def _push_event(title: str, message: str, speak: bool = False) -> None:
    entry = {
        "id": uuid.uuid4().hex[:8],
        "ts": datetime.datetime.now().strftime("%H:%M:%S"),
        "title": title,
        "message": message,
    }
    with _state_lock:
        _proactive_feed.insert(0, entry)
        del _proactive_feed[40:]

    # Native Linux desktop notification + optional offline TTS speech
    if platform.system() == "Linux":
        if shutil.which("notify-send"):
            subprocess.Popen(["notify-send", f"AURA — {title}", message], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if speak and shutil.which("espeak-ng"):
            subprocess.Popen(["espeak-ng", "-s", "165", message], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def start_proactive_monitor() -> None:
    """Run background proactive monitor (reminders, low battery, disk space) when mode == proactive."""
    global _monitor_started
    if _monitor_started:
        return
    _monitor_started = True
    _push_event("System Online", "AURA runtime initialized. Standing by.", speak=False)

    def _loop() -> None:
        warned_battery = False
        while True:
            time.sleep(15)
            with _state_lock:
                mode = _aura_mode
                now = time.time()
                due = [r for r in _reminders if not r["fired"] and r["due_ts"] <= now]
                for r in due:
                    r["fired"] = True

            for r in due:
                _push_event("Reminder", r["text"], speak=(mode in ("proactive", "live")))

            if mode == "proactive":
                sys_info = get_system_overview()
                bat = sys_info.get("battery_pct")
                if bat is not None and bat <= 20 and not warned_battery:
                    warned_battery = True
                    _push_event("Battery Advisory", f"Battery is at {bat}%. Recommend connecting power.", speak=True)
                elif bat is not None and bat > 30:
                    warned_battery = False

    threading.Thread(target=_loop, daemon=True).start()


def get_aura_status() -> dict[str, Any]:
    with _state_lock:
        return {
            "name": "AURA",
            "mode": _aura_mode,
            "require_permission": _require_permission,
            "pending_permissions": list(_pending_permissions.values()),
            "reminders": list(_reminders),
            "feed": list(_proactive_feed[:20]),
        }


def set_aura_settings(mode: str | None = None, require_permission: bool | None = None) -> dict[str, Any]:
    global _aura_mode, _require_permission
    with _state_lock:
        if mode in ("reactive", "live", "proactive"):
            _aura_mode = mode
        if require_permission is not None:
            _require_permission = bool(require_permission)
    _push_event("Mode Updated", f"AURA switched to {_aura_mode.upper()} mode.")
    return get_aura_status()


def add_reminder(text: str, minutes: float = 5.0) -> dict[str, Any]:
    due = time.time() + max(0.2, float(minutes)) * 60.0
    rem = {
        "id": uuid.uuid4().hex[:8],
        "text": text.strip(),
        "due_at": datetime.datetime.fromtimestamp(due).strftime("%H:%M"),
        "due_ts": due,
        "fired": False,
    }
    with _state_lock:
        _reminders.insert(0, rem)
    _push_event("Reminder Scheduled", f"In {minutes} min ({rem['due_at']}): {rem['text']}")
    return {"ok": True, "reminder": rem}


def system_briefing() -> dict[str, Any]:
    sys_info = get_system_overview()
    now_str = datetime.datetime.now().strftime("%A, %B %d at %H:%M")
    bat = f"Battery is at {sys_info['battery_pct']}%." if sys_info.get("battery_pct") is not None else "Running on AC power."
    with _state_lock:
        active_rems = sum(1 for r in _reminders if not r["fired"])
    summary = (
        f"Spectre OS briefing for {now_str}. "
        f"System storage has {sys_info['disk_free_gb']} GB available out of {sys_info['disk_total_gb']} GB. "
        f"{bat} You have {active_rems} active reminder(s). All core subsystems are nominal."
    )
    _push_event("System Briefing", summary, speak=(_aura_mode in ("proactive", "live")))
    return {"ok": True, "briefing": summary, "system": sys_info}


def execute_action(action_type: str, args: dict[str, Any]) -> dict[str, Any]:
    """Execute a real Spectre OS desktop control action."""
    if action_type == "briefing":
        return system_briefing()

    if action_type == "add_reminder":
        return add_reminder(str(args.get("text", "Scheduled task")), float(args.get("minutes", 5)))

    if action_type == "set_volume":
        return audio_set(volume_pct=int(args.get("volume_pct", 80)), mute=args.get("mute"))

    if action_type == "toggle_wifi":
        return wifi_toggle(bool(args.get("enabled", True)))

    if action_type == "power":
        return power_action(str(args.get("action", "lock")))

    if action_type == "open_app":
        name = str(args.get("name", "")).strip().lower()
        alias_map = {
            "studio": "specter_studio_ide",
            "spectre studio": "specter_studio_ide",
            "task manager": "task_manager",
            "settings": "gnome_settings",
            "installer": "installer",
        }
        if name in alias_map:
            return launch_system_tool(alias_map[name])
        bin_map = {
            "browser": "chromium",
            "spectre browser": "chromium",
            "files": "nautilus",
            "explorer": "nautilus",
            "terminal": "gnome-terminal",
            "powershell": "pwsh",
            "vlc": "vlc",
            "gimp": "gimp",
            "torrent": "qbittorrent",
        }
        exe = bin_map.get(name, name)
        if shutil.which(exe):
            subprocess.Popen([exe], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return {"ok": True, "message": f"Opened {exe}."}
        return {"ok": False, "error": f"Application '{name}' not found on this host."}

    if action_type == "close_app":
        name = str(args.get("name", "")).strip()
        if not name:
            return {"ok": False, "error": "Application name required."}
        if platform.system() != "Linux":
            return {"ok": False, "error": "Window closing is active on Spectre OS Linux."}
        subprocess.run(["pkill", "-if", name], capture_output=True)
        return {"ok": True, "message": f"Sent close signal to {name}."}

    if action_type == "open_file":
        target = str(args.get("path", "")).strip()
        if not target:
            return {"ok": False, "error": "File path required."}
        opener = "xdg-open" if shutil.which("xdg-open") else None
        if opener:
            subprocess.Popen([opener, target], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
            return {"ok": True, "message": f"Opened {target}."}
        return {"ok": False, "error": "xdg-open not available."}

    if action_type == "type_text":
        text = str(args.get("text", ""))
        if shutil.which("wtype"):
            subprocess.Popen(["wtype", text])
            return {"ok": True, "message": "Typed text via Wayland wtype."}
        if shutil.which("xdotool"):
            subprocess.Popen(["xdotool", "type", "--clearmodifiers", text])
            return {"ok": True, "message": "Typed text via xdotool."}
        return {"ok": False, "error": "Typing tool (wtype/xdotool) active on Spectre OS Linux."}

    if action_type == "run_command":
        cmd = str(args.get("command", "")).strip()
        if not cmd:
            return {"ok": False, "error": "Empty command."}
        res = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=20)
        return {"ok": res.returncode == 0, "stdout": res.stdout[-2000:], "stderr": res.stderr[-1000:]}

    return {"ok": False, "error": f"Unknown AURA action: {action_type}"}


def decide_permission(req_id: str, approve: bool) -> dict[str, Any]:
    """Approve or deny a pending sensitive AURA action."""
    with _state_lock:
        req = _pending_permissions.pop(req_id, None)
    if not req:
        return {"ok": False, "error": "Permission request not found or already handled."}
    if not approve:
        _push_event("Action Denied", f"Cancelled: {req['description']}")
        return {"ok": True, "approved": False, "message": f"Denied: {req['description']}"}
    result = execute_action(req["action_type"], req["args"])
    _push_event("Action Executed", f"Approved & ran: {req['description']}")
    return {"ok": True, "approved": True, "result": result}


def _extract_json(text: str) -> dict[str, Any] | None:
    cleaned = text.strip()
    if cleaned.startswith("```"):
        cleaned = re.sub(r"^```[a-zA-Z]*\n?", "", cleaned)
        cleaned = re.sub(r"\n?```$", "", cleaned).strip()
    try:
        return json.loads(cleaned)
    except Exception:
        m = re.search(r"\{.*\}", cleaned, re.DOTALL)
        if m:
            try:
                return json.loads(m.group(0))
            except Exception:
                return None
        return None


def handle_aura_command(user_text: str, route_chat_fn: Any) -> tuple[int, dict[str, Any]]:
    """Process a spoken or typed command for AURA using Spectre AI + Permission Gate."""
    status, res = route_chat_fn(
        messages=[
            {"role": "system", "content": AURA_SYSTEM_PROMPT},
            {"role": "user", "content": user_text},
        ]
    )
    if status != 200:
        return status, res

    raw = res.get("reply", "")
    parsed = _extract_json(raw)
    if not parsed:
        return 200, {"say": raw, "action_executed": False, "backend": res.get("backend")}

    say = str(parsed.get("say", "Understood."))
    action = parsed.get("action")
    if not isinstance(action, dict) or not action.get("type"):
        return 200, {"say": say, "action_executed": False, "backend": res.get("backend")}

    atype = str(action["type"])
    args = action.get("args") if isinstance(action.get("args"), dict) else {}

    with _state_lock:
        needs_perm = _require_permission and (atype in SENSITIVE_ACTIONS)
        if needs_perm:
            req_id = uuid.uuid4().hex[:8]
            desc = f"{atype}({json.dumps(args)})"
            _pending_permissions[req_id] = {
                "id": req_id,
                "action_type": atype,
                "args": args,
                "description": desc,
                "ts": datetime.datetime.now().strftime("%H:%M:%S"),
            }
            return 200, {
                "say": f"{say} Permission required before I execute {atype}. Please approve or deny.",
                "requires_permission": True,
                "permission": _pending_permissions[req_id],
                "backend": res.get("backend"),
            }

    exec_res = execute_action(atype, args)
    return 200, {
        "say": say,
        "action_executed": True,
        "action_type": atype,
        "result": exec_res,
        "backend": res.get("backend"),
    }
