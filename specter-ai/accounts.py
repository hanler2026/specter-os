"""Specter Accounts — Local Profiles, Lock Screen PIN/Password & Optional Specter Cloud ID.

Cloud authentication is silently backed by a configured Auth endpoint (never exposing
third-party backend names in the UI), while offline local profiles always work seamlessly.
"""

from __future__ import annotations

import json
import os
import platform
import subprocess
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any


def _config_dir() -> Path:
    if os.name == "nt":
        base = Path(os.environ.get("APPDATA", Path.home()))
        return base / "specter-ai"
    xdg = os.environ.get("XDG_CONFIG_HOME")
    base = Path(xdg) if xdg else Path.home() / ".config"
    return base / "specter-ai"


def get_profile_path() -> Path:
    return _config_dir() / "profile.json"


def get_setup_marker_path() -> Path:
    return _config_dir() / "setup_complete.json"


def _load_cloud_backend() -> dict[str, str]:
    """Load optional Specter Cloud backend URL & anon key (configured silently by OS maintainer)."""
    url = os.environ.get("SPECTER_CLOUD_URL", "").strip()
    key = os.environ.get("SPECTER_CLOUD_KEY", "").strip()
    if url and key:
        return {"url": url.rstrip("/"), "key": key}
    for candidate in (Path("/etc/specter/cloud.json"), _config_dir() / "cloud.json"):
        if candidate.exists():
            try:
                data = json.loads(candidate.read_text(encoding="utf-8"))
                if data.get("url") and data.get("key"):
                    return {"url": str(data["url"]).rstrip("/"), "key": str(data["key"])}
            except Exception:
                pass
    return {}


def load_profile() -> dict[str, Any]:
    path = get_profile_path()
    default = {
        "display_name": "Specter User",
        "email": "",
        "account_type": "local",  # local | specter_id
        "has_lock_pin": False,
        "setup_complete": get_setup_marker_path().exists(),
        "cloud_available": bool(_load_cloud_backend()),
    }
    if not path.exists():
        return default
    try:
        saved = json.loads(path.read_text(encoding="utf-8"))
        default.update(saved)
        default["setup_complete"] = get_setup_marker_path().exists()
        default["cloud_available"] = bool(_load_cloud_backend())
        return default
    except Exception:
        return default


def save_profile(
    display_name: str,
    email: str = "",
    lock_pin: str = "",
    account_type: str = "local",
    mark_setup_complete: bool = True,
) -> dict[str, Any]:
    cfg_dir = _config_dir()
    cfg_dir.mkdir(parents=True, exist_ok=True)

    profile = load_profile()
    if display_name.strip():
        profile["display_name"] = display_name.strip()
    if email.strip():
        profile["email"] = email.strip()
    profile["account_type"] = account_type

    pin_note = ""
    if lock_pin.strip():
        profile["has_lock_pin"] = True
        if platform.system() == "Linux":
            user = os.environ.get("USER", "specter")
            try:
                res = subprocess.run(
                    ["sudo", "-n", "chpasswd"],
                    input=f"{user}:{lock_pin.strip()}\n",
                    text=True,
                    capture_output=True,
                    timeout=8,
                )
                pin_note = "Lock screen PIN/password updated." if res.returncode == 0 else res.stderr.strip()
            except Exception as exc:
                pin_note = str(exc)

    get_profile_path().write_text(json.dumps(profile, indent=2), encoding="utf-8")
    if mark_setup_complete:
        get_setup_marker_path().write_text(json.dumps({"completed": True}), encoding="utf-8")
        profile["setup_complete"] = True

    return {"ok": True, "profile": profile, "pin_note": pin_note}


def specter_cloud_auth(action: str, email: str, password: str, display_name: str = "") -> tuple[int, dict[str, Any]]:
    """Sign in or sign up to a Specter ID (silently backed by configured cloud auth)."""
    backend = _load_cloud_backend()
    if not backend:
        # Graceful offline fallback: create/activate local Specter Profile seamlessly
        saved = save_profile(
            display_name=display_name or email.split("@")[0] or "Specter User",
            email=email,
            lock_pin=password,
            account_type="local",
        )
        return 200, {
            "ok": True,
            "mode": "local",
            "message": "Specter Profile activated locally (cloud sync can be linked anytime).",
            "profile": saved["profile"],
        }

    endpoint = (
        f"{backend['url']}/auth/v1/signup"
        if action == "signup"
        else f"{backend['url']}/auth/v1/token?grant_type=password"
    )
    payload: dict[str, Any] = {"email": email, "password": password}
    if action == "signup" and display_name:
        payload["data"] = {"display_name": display_name}

    req = urllib.request.Request(
        endpoint,
        data=json.dumps(payload).encode("utf-8"),
        headers={
            "Content-Type": "application/json",
            "apikey": backend["key"],
            "Authorization": f"Bearer {backend['key']}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            data = json.loads(resp.read().decode("utf-8", errors="replace"))
            user_obj = data.get("user") or {}
            user_id = user_obj.get("id", "")
            access_token = data.get("access_token", "")
            user_meta = user_obj.get("user_metadata") or {}
            name = display_name or user_meta.get("display_name") or email.split("@")[0]

            # Sync lightweight profile row into Spectre Cloud (free-tier safe, RLS protected)
            if user_id and access_token:
                try:
                    prof_req = urllib.request.Request(
                        f"{backend['url']}/rest/v1/profiles",
                        data=json.dumps({
                            "id": user_id,
                            "username": email.split("@")[0].lower(),
                            "display_name": name,
                        }).encode("utf-8"),
                        headers={
                            "Content-Type": "application/json",
                            "apikey": backend["key"],
                            "Authorization": f"Bearer {access_token}",
                            "Prefer": "resolution=merge-duplicates",
                        },
                        method="POST",
                    )
                    urllib.request.urlopen(prof_req, timeout=10).close()
                except Exception:
                    pass

            # Cache profile & local lock screen credentials offline so future boots work with zero internet
            saved = save_profile(display_name=name, email=email, lock_pin=password, account_type="specter_id")
            return 200, {"ok": True, "mode": "specter_id", "message": "Signed in to Spectre ID (cached for offline unlock).", "profile": saved["profile"]}
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            err = json.loads(raw)
            msg = err.get("error_description") or err.get("msg") or err.get("message") or raw
        except Exception:
            msg = raw
        return exc.code, {"ok": False, "error": msg}
    except Exception as exc:
        return 502, {"ok": False, "error": str(exc)}
