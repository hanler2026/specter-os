"""Specter Social, Specter Mail & Specter Gallery backend for Specter OS."""

from __future__ import annotations

import datetime
import json
import os
from pathlib import Path
from typing import Any

IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg", ".bmp"}


def _data_dir() -> Path:
    base = Path(os.environ.get("APPDATA", Path.home())) if os.name == "nt" else Path.home() / ".config"
    d = base / "specter-ai" / "comm"
    d.mkdir(parents=True, exist_ok=True)
    return d


def _load_json(name: str, default: Any) -> Any:
    p = _data_dir() / name
    if not p.exists():
        return default
    try:
        return json.loads(p.read_text(encoding="utf-8"))
    except Exception:
        return default


def _save_json(name: str, data: Any) -> None:
    (_data_dir() / name).write_text(json.dumps(data, indent=2), encoding="utf-8")


# ---------------- SPECTER SOCIAL (CONTACTS & MESSAGING) ----------------
def get_social_state() -> dict[str, Any]:
    contacts = _load_json("contacts.json", [])
    messages = _load_json(
        "messages.json",
        [
            {
                "id": "welcome-1",
                "from": "Specter Team (@specter)",
                "to": "you",
                "text": "Welcome to Specter Social! Add other Specter OS users by username or email to message them directly.",
                "ts": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
            }
        ],
    )
    return {"contacts": contacts, "messages": messages}


def add_contact(handle: str, display_name: str = "") -> dict[str, Any]:
    handle = handle.strip()
    if not handle:
        return {"ok": False, "error": "Username or email is required."}
    contacts = _load_json("contacts.json", [])
    if not any(c["handle"].lower() == handle.lower() for c in contacts):
        contacts.append({"handle": handle, "name": display_name.strip() or handle})
        _save_json("contacts.json", contacts)
    return {"ok": True, "contacts": contacts}


def send_social_message(to_handle: str, text: str, sender: str = "Me") -> dict[str, Any]:
    if not to_handle.strip() or not text.strip():
        return {"ok": False, "error": "Recipient and message are required."}
    messages = _load_json("messages.json", [])
    msg = {
        "id": f"m-{len(messages) + 1}",
        "from": sender,
        "to": to_handle.strip(),
        "text": text.strip(),
        "ts": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
    }
    messages.append(msg)
    _save_json("messages.json", messages)
    return {"ok": True, "message": msg, "messages": messages}


# ---------------- SPECTER MAIL ----------------
def get_mail_state() -> dict[str, Any]:
    mails = _load_json(
        "mail.json",
        [
            {
                "id": "mail-1",
                "folder": "inbox",
                "from": "welcome@specter-os.local",
                "to": "you@specter-os.local",
                "subject": "Welcome to Specter Mail",
                "body": "Your built-in Specter OS email client is ready. Send messages to any Specter user by email or handle.",
                "ts": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
            }
        ],
    )
    return {"mails": mails}


def send_mail(to_email: str, subject: str, body: str, sender: str = "you@specter-os.local") -> dict[str, Any]:
    if not to_email.strip() or not subject.strip():
        return {"ok": False, "error": "Recipient email and subject are required."}
    mails = _load_json("mail.json", [])
    entry = {
        "id": f"mail-{len(mails) + 1}",
        "folder": "sent",
        "from": sender,
        "to": to_email.strip(),
        "subject": subject.strip(),
        "body": body.strip(),
        "ts": datetime.datetime.now().strftime("%Y-%m-%d %H:%M"),
    }
    mails.insert(0, entry)
    _save_json("mail.json", mails)
    return {"ok": True, "mail": entry, "mails": mails}


# ---------------- SPECTER GALLERY ----------------
def list_gallery_images(limit: int = 80) -> list[dict[str, Any]]:
    """Scan user Pictures, Downloads, and Desktop for images."""
    roots = [Path.home() / "Pictures", Path.home() / "Downloads", Path.home() / "Desktop"]
    items = []
    for root in roots:
        if not root.exists():
            continue
        try:
            for p in root.iterdir():
                if p.is_file() and p.suffix.lower() in IMAGE_EXTS:
                    items.append(
                        {
                            "name": p.name,
                            "folder": root.name,
                            "path": str(p.resolve()),
                            "size_kb": round(p.stat().st_size / 1024, 1),
                        }
                    )
                    if len(items) >= limit:
                        return items
        except Exception:
            pass
    return items
