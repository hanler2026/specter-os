"""Specter ID sessions and private local profile storage.

The cloud password is exchanged with Supabase Auth only. It is never used as the
Linux account password and is never written to disk.
"""

from __future__ import annotations

import json
import os
import time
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


def _session_path() -> Path:
    return _config_dir() / "session.json"


def _load_json(path: Path) -> dict[str, Any]:
    try:
        value = json.loads(path.read_text(encoding="utf-8"))
        return value if isinstance(value, dict) else {}
    except (OSError, json.JSONDecodeError):
        return {}


def _write_private_json(path: Path, value: dict[str, Any]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    if os.name != "nt":
        try:
            os.chmod(path.parent, 0o700)
        except OSError:
            pass
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(value, indent=2), encoding="utf-8")
    if os.name != "nt":
        try:
            os.chmod(temporary, 0o600)
        except OSError:
            pass
    temporary.replace(path)


def _load_cloud_backend() -> dict[str, str]:
    """Load the public Supabase URL and anon key supplied with the OS image."""
    url = os.environ.get("SPECTER_CLOUD_URL", "").strip()
    key = os.environ.get("SPECTER_CLOUD_KEY", "").strip()
    if url and key:
        return {"url": url.rstrip("/"), "key": key}
    for candidate in (Path("/etc/specter/cloud.json"), _config_dir() / "cloud.json"):
        data = _load_json(candidate)
        if data.get("url") and data.get("key"):
            return {"url": str(data["url"]).rstrip("/"), "key": str(data["key"])}
    return {}


def _auth_request(url: str, key: str, payload: dict[str, Any], token: str = "") -> tuple[int, dict[str, Any]]:
    headers = {"Content-Type": "application/json", "apikey": key}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(
        url,
        data=json.dumps(payload).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            return exc.code, json.loads(raw)
        except json.JSONDecodeError:
            return exc.code, {"message": raw or str(exc)}
    except Exception as exc:
        return 502, {"message": str(exc)}


def _save_cloud_session(auth_response: dict[str, Any]) -> dict[str, Any] | None:
    session = auth_response.get("session") if isinstance(auth_response.get("session"), dict) else auth_response
    access_token = session.get("access_token")
    user = session.get("user") or auth_response.get("user") or {}
    if not access_token or not isinstance(user, dict) or not user.get("id"):
        return None
    saved = {
        "access_token": str(access_token),
        "refresh_token": str(session.get("refresh_token", "")),
        "expires_at": int(session.get("expires_at") or (time.time() + int(session.get("expires_in", 3600)))),
        "user": {"id": str(user["id"]), "email": str(user.get("email", ""))},
    }
    _write_private_json(_session_path(), saved)
    return saved


def _valid_cloud_session() -> dict[str, Any] | None:
    session = _load_json(_session_path())
    if not session.get("access_token") or not session.get("user", {}).get("id"):
        return None
    if int(session.get("expires_at", 0)) > time.time() + 60:
        return session

    backend = _load_cloud_backend()
    refresh_token = session.get("refresh_token")
    if not backend or not refresh_token:
        clear_cloud_session()
        return None
    status, data = _auth_request(
        f"{backend['url']}/auth/v1/token?grant_type=refresh_token",
        backend["key"],
        {"refresh_token": refresh_token},
    )
    refreshed = _save_cloud_session(data) if status < 300 else None
    if not refreshed:
        clear_cloud_session()
        return None
    refreshed["user"] = refreshed.get("user") or session["user"]
    _write_private_json(_session_path(), refreshed)
    return refreshed


def clear_cloud_session() -> None:
    try:
        _session_path().unlink()
    except FileNotFoundError:
        pass


def account_session_status() -> dict[str, Any]:
    session = _valid_cloud_session()
    if not session:
        return {"authenticated": False, "user": None}
    profile = load_profile()
    return {
        "authenticated": True,
        "user": session["user"],
        "display_name": profile.get("display_name", "Specter User"),
    }


def load_profile() -> dict[str, Any]:
    default = {
        "display_name": "Specter User",
        "email": "",
        "account_type": "local",
        "setup_complete": get_setup_marker_path().exists(),
        "cloud_available": bool(_load_cloud_backend()),
    }
    saved = _load_json(get_profile_path())
    default.update({key: value for key, value in saved.items() if key in {"display_name", "email", "account_type"}})
    default["setup_complete"] = get_setup_marker_path().exists()
    default["cloud_available"] = bool(_load_cloud_backend())
    default["authenticated"] = bool(_valid_cloud_session())
    return default


def save_profile(
    display_name: str = "",
    email: str = "",
    account_type: str | None = None,
    mark_setup_complete: bool = True,
) -> dict[str, Any]:
    profile = load_profile()
    if display_name.strip():
        profile["display_name"] = display_name.strip()[:120]
    if email.strip():
        profile["email"] = email.strip()[:320]
    if account_type in ("local", "specter_id"):
        profile["account_type"] = account_type
    _write_private_json(get_profile_path(), {
        "display_name": profile["display_name"],
        "email": profile["email"],
        "account_type": profile["account_type"],
    })
    if mark_setup_complete:
        _write_private_json(get_setup_marker_path(), {"completed": True})
        profile["setup_complete"] = True
    return {"ok": True, "profile": profile}


def specter_cloud_auth(action: str, email: str = "", password: str = "", display_name: str = "") -> tuple[int, dict[str, Any]]:
    """Create a Specter ID or start a session using Supabase email/password auth."""
    if action == "logout":
        session = _valid_cloud_session()
        backend = _load_cloud_backend()
        if session and backend:
            _auth_request(f"{backend['url']}/auth/v1/logout", backend["key"], {}, session["access_token"])
        clear_cloud_session()
        saved = save_profile(account_type="local", mark_setup_complete=False)
        return 200, {"ok": True, "message": "Signed out of your Specter Account.", "profile": saved["profile"]}

    if action not in ("signin", "signup"):
        return 400, {"ok": False, "error": "Choose sign in or create account."}
    if not email.strip() or not password:
        return 400, {"ok": False, "error": "Email and password are required."}
    backend = _load_cloud_backend()
    if not backend:
        return 503, {"ok": False, "error": "Specter Account services are unavailable on this image. Continue offline or try again later."}

    endpoint = "/auth/v1/signup" if action == "signup" else "/auth/v1/token?grant_type=password"
    payload: dict[str, Any] = {"email": email.strip(), "password": password}
    if action == "signup" and display_name.strip():
        payload["data"] = {"display_name": display_name.strip()[:120]}
    status, data = _auth_request(f"{backend['url']}{endpoint}", backend["key"], payload)
    if status >= 300:
        message = data.get("msg") or data.get("message") or data.get("error_description") or data.get("error") or "Authentication failed."
        normalized = str(message).lower()
        if status == 429:
            safe_message = "Too many attempts. Wait a little, then try again."
        elif action == "signin" and status in (400, 401):
            safe_message = "That email and password could not be verified. Check your details and email confirmation, then try again."
        elif action == "signup" and any(word in normalized for word in ("already registered", "already exists", "user exists")):
            safe_message = "An account with this email already exists. Try signing in instead."
        elif action == "signup" and "email" in normalized:
            safe_message = "Check the email address and try again."
        elif action == "signup" and "password" in normalized:
            safe_message = "Choose a stronger password and try again."
        elif status >= 500:
            safe_message = "Specter Account services are temporarily unavailable. Try again later."
        else:
            safe_message = "We could not complete that request. Check your details and try again."
        return status, {"ok": False, "error": safe_message}

    session = _save_cloud_session(data)
    if not session:
        if action == "signup" and data.get("user"):
            return 202, {
                "ok": False,
                "requires_email_confirmation": True,
                "error": "Your Specter Account was created. Check your email for a confirmation link, then sign in.",
            }
        return 502, {"ok": False, "error": "Your account could not be signed in. Check your connection and try again."}

    user = session["user"]
    user_meta = (data.get("user") or {}).get("user_metadata") or {}
    name = display_name.strip() or user_meta.get("display_name") or email.split("@", 1)[0]
    saved = save_profile(display_name=name, email=user.get("email", email.strip()), account_type="specter_id", mark_setup_complete=False)
    _upsert_cloud_profile(backend, session, name)
    return 200, {"ok": True, "mode": "specter_id", "message": "Your Specter Account is signed in on this device.", "profile": saved["profile"]}


def _upsert_cloud_profile(backend: dict[str, str], session: dict[str, Any], display_name: str) -> None:
    user = session.get("user", {})
    user_id = user.get("id", "")
    if not user_id:
        return
    username = f"user-{user_id[:12]}"
    payload = json.dumps({"id": user_id, "username": username, "display_name": display_name}).encode("utf-8")
    req = urllib.request.Request(
        f"{backend['url']}/rest/v1/profiles?on_conflict=id",
        data=payload,
        headers={
            "Content-Type": "application/json",
            "apikey": backend["key"],
            "Authorization": f"Bearer {session['access_token']}",
            "Prefer": "resolution=merge-duplicates,return=minimal",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=10):
            pass
    except Exception:
        # Authentication remains valid if the optional public profile table is not migrated yet.
        pass
