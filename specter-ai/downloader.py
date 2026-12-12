"""Spectre Download Manager — Fast Direct File, Resumable & Media Downloader for Spectre OS."""

from __future__ import annotations

import datetime
import shutil
import subprocess
import threading
import urllib.parse
import urllib.request
import uuid
from pathlib import Path
from typing import Any

_lock = threading.Lock()
_downloads: list[dict[str, Any]] = []


def _downloads_dir() -> Path:
    d = Path.home() / "Downloads"
    d.mkdir(parents=True, exist_ok=True)
    return d


def list_downloads() -> list[dict[str, Any]]:
    with _lock:
        return list(_downloads)


def start_download(url: str, mode: str = "file") -> dict[str, Any]:
    """Start a background download to ~/Downloads (direct file or yt-dlp media)."""
    clean_url = url.strip()
    if not clean_url.startswith(("http://", "https://")):
        return {"ok": False, "error": "URL must start with http:// or https://"}

    parsed = urllib.parse.urlparse(clean_url)
    guess_name = Path(urllib.parse.unquote(parsed.path)).name or f"download-{uuid.uuid4().hex[:6]}"
    job = {
        "id": uuid.uuid4().hex[:8],
        "url": clean_url,
        "filename": guess_name,
        "mode": mode,
        "status": "downloading",
        "progress_pct": 0,
        "size_mb": 0.0,
        "saved_to": "",
        "error": "",
        "started_at": datetime.datetime.now().strftime("%H:%M:%S"),
    }
    with _lock:
        _downloads.insert(0, job)
        del _downloads[40:]

    def _worker() -> None:
        dest_dir = _downloads_dir()
        try:
            if mode == "media" and shutil.which("yt-dlp"):
                cmd = ["yt-dlp", "-o", str(dest_dir / "%(title)s.%(ext)s"), clean_url]
                res = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
                with _lock:
                    if res.returncode == 0:
                        job["status"] = "completed"
                        job["progress_pct"] = 100
                        job["saved_to"] = str(dest_dir)
                    else:
                        job["status"] = "failed"
                        job["error"] = (res.stderr or res.stdout)[-300:]
                return

            dest = dest_dir / guess_name
            if shutil.which("aria2c"):
                cmd = ["aria2c", "-x", "8", "-s", "8", "-c", "-d", str(dest_dir), "-o", guess_name, clean_url]
                res = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
                with _lock:
                    if res.returncode == 0 and dest.exists():
                        job["status"] = "completed"
                        job["progress_pct"] = 100
                        job["size_mb"] = round(dest.stat().st_size / (1024 * 1024), 2)
                        job["saved_to"] = str(dest)
                    else:
                        job["status"] = "failed"
                        job["error"] = (res.stderr or res.stdout)[-300:]
                return

            # Pure-Python streaming fallback (works everywhere including Windows preview)
            req = urllib.request.Request(clean_url, headers={"User-Agent": "SpectreOS-Downloader/0.2"})
            with urllib.request.urlopen(req, timeout=30) as resp:
                total = int(resp.headers.get("Content-Length", "0") or "0")
                downloaded = 0
                with open(dest, "wb") as fh:
                    while True:
                        chunk = resp.read(65536)
                        if not chunk:
                            break
                        fh.write(chunk)
                        downloaded += len(chunk)
                        with _lock:
                            job["size_mb"] = round(downloaded / (1024 * 1024), 2)
                            if total > 0:
                                job["progress_pct"] = min(99, round((downloaded / total) * 100))
            with _lock:
                job["status"] = "completed"
                job["progress_pct"] = 100
                job["saved_to"] = str(dest)
        except Exception as exc:
            with _lock:
                job["status"] = "failed"
                job["error"] = str(exc)

    threading.Thread(target=_worker, daemon=True).start()
    return {"ok": True, "job": job}
