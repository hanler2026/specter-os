"""Spectre Explorer — Liquid Glass File Manager & AI Natural-Language File Search."""

from __future__ import annotations

import datetime
import os
import shutil
from pathlib import Path
from typing import Any


def _home() -> Path:
    return Path.home().resolve()


def list_directory(path_str: str = "") -> dict[str, Any]:
    target = Path(path_str).expanduser().resolve() if path_str else _home()
    if not target.exists() or not target.is_dir():
        return {"ok": False, "error": f"Folder not found: {target}"}

    entries = []
    try:
        for p in sorted(target.iterdir(), key=lambda x: (not x.is_dir(), x.name.lower())):
            if p.name.startswith("."):
                continue
            try:
                st = p.stat()
                entries.append(
                    {
                        "name": p.name,
                        "path": str(p),
                        "is_dir": p.is_dir(),
                        "ext": p.suffix.lower() if p.is_file() else "",
                        "size_bytes": 0 if p.is_dir() else st.st_size,
                        "modified": datetime.datetime.fromtimestamp(st.st_mtime).strftime("%Y-%m-%d %H:%M"),
                    }
                )
            except OSError:
                continue
    except PermissionError:
        return {"ok": False, "error": f"Permission denied: {target}"}

    quick_access = []
    for name in ("Desktop", "Documents", "Pictures", "Music", "Videos", "Downloads", "SpecterApps"):
        d = _home() / name
        if d.exists():
            quick_access.append({"name": name, "path": str(d)})

    return {
        "ok": True,
        "path": str(target),
        "parent": str(target.parent) if target.parent != target else "",
        "entries": entries[:300],
        "quick_access": quick_access,
    }


def storage_overview() -> dict[str, Any]:
    usage = shutil.disk_usage(_home())
    total_gb = round(usage.total / (1024**3), 1)
    used_gb = round(usage.used / (1024**3), 1)
    free_gb = round(usage.free / (1024**3), 1)
    used_pct = round((usage.used / usage.total) * 100) if usage.total else 0

    drives = [{"name": "Spectre System Disk", "path": str(_home()), "free_gb": free_gb, "total_gb": total_gb}]
    media_root = Path("/media") / os.environ.get("USER", "specter")
    if media_root.exists():
        for m in media_root.iterdir():
            if m.is_dir():
                try:
                    u = shutil.disk_usage(m)
                    drives.append(
                        {
                            "name": m.name,
                            "path": str(m),
                            "free_gb": round(u.free / (1024**3), 1),
                            "total_gb": round(u.total / (1024**3), 1),
                        }
                    )
                except OSError:
                    pass

    return {
        "total_gb": total_gb,
        "used_gb": used_gb,
        "free_gb": free_gb,
        "used_pct": used_pct,
        "drives": drives,
    }


def create_folder(parent_path: str, name: str) -> dict[str, Any]:
    clean = name.strip().replace("/", "").replace("\\", "")
    if not clean:
        return {"ok": False, "error": "Folder name is required."}
    target = Path(parent_path).expanduser().resolve() / clean
    target.mkdir(parents=True, exist_ok=True)
    return {"ok": True, "path": str(target)}


def delete_item(path_str: str) -> dict[str, Any]:
    target = Path(path_str).expanduser().resolve()
    if not str(target).startswith(str(_home())):
        return {"ok": False, "error": "For safety, Explorer delete is restricted to your Home directory."}
    if not target.exists():
        return {"ok": False, "error": "Item not found."}
    if target.is_dir():
        shutil.rmtree(target)
    else:
        target.unlink()
    return {"ok": True}


def ai_file_search(query: str, limit: int = 40) -> dict[str, Any]:
    """Natural-language file search across user folders (e.g. 'find the pdf I downloaded')."""
    q = query.lower().strip()
    ext_filters: set[str] = set()
    if "pdf" in q:
        ext_filters.add(".pdf")
    if any(w in q for w in ("image", "photo", "picture", "png", "jpg")):
        ext_filters.update({".png", ".jpg", ".jpeg", ".webp", ".svg"})
    if any(w in q for w in ("video", "movie", "mp4")):
        ext_filters.update({".mp4", ".mkv", ".mov", ".avi", ".webm"})
    if any(w in q for w in ("music", "audio", "mp3", "song")):
        ext_filters.update({".mp3", ".wav", ".flac", ".ogg"})
    if any(w in q for w in ("apk", "android")):
        ext_filters.add(".apk")
    if any(w in q for w in ("exe", "windows", "installer")):
        ext_filters.update({".exe", ".msi"})

    stop_words = {"find", "the", "my", "i", "downloaded", "last", "week", "file", "files", "in", "show", "me", "pdf", "image", "photo", "video", "music", "apk", "exe"}
    keywords = [w for w in q.split() if w not in stop_words and len(w) > 1]

    roots = [_home() / d for d in ("Downloads", "Documents", "Desktop", "Pictures", "Videos", "Music", "SpecterApps")]
    results = []
    for root in roots:
        if not root.exists():
            continue
        try:
            for p in root.rglob("*"):
                if not p.is_file() or p.name.startswith("."):
                    continue
                if ext_filters and p.suffix.lower() not in ext_filters:
                    continue
                if keywords and not any(k in p.name.lower() for k in keywords):
                    continue
                st = p.stat()
                results.append(
                    {
                        "name": p.name,
                        "path": str(p),
                        "folder": root.name,
                        "size_kb": round(st.st_size / 1024, 1),
                        "modified": datetime.datetime.fromtimestamp(st.st_mtime).strftime("%Y-%m-%d %H:%M"),
                        "mtime": st.st_mtime,
                    }
                )
                if len(results) >= limit * 2:
                    break
        except Exception:
            continue

    results.sort(key=lambda r: r["mtime"], reverse=True)
    return {"ok": True, "query": query, "results": results[:limit]}
