"""Spectre Drop — Offline LAN Peer-to-Peer Discovery, Fast File Transfer & Nearby Chat.

Allows nearby Spectre OS PCs on the same Wi-Fi, Hotspot, or LAN to automatically
discover each other, chat, and transfer files at full local speed with ZERO internet required.
"""

from __future__ import annotations

import base64
import datetime
import json
import os
import platform
import socket
import threading
import time
import urllib.request
from pathlib import Path
from typing import Any

BEACON_PORT = 41234
_peers: dict[str, dict[str, Any]] = {}
_nearby_messages: list[dict[str, Any]] = []
_started = False


def _local_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("10.255.255.255", 1))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def start_nearby_beacon(gateway_port: int = 11435, display_name: str = "Specter PC") -> None:
    """Start background UDP LAN broadcast & listener threads."""
    global _started
    if _started:
        return
    _started = True
    my_host = platform.node()

    def _broadcaster() -> None:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        while True:
            try:
                payload = json.dumps(
                    {
                        "app": "spectre-drop",
                        "host": my_host,
                        "name": display_name,
                        "ip": _local_ip(),
                        "port": gateway_port,
                    }
                ).encode("utf-8")
                sock.sendto(payload, ("255.255.255.255", BEACON_PORT))
            except Exception:
                pass
            time.sleep(5)

    def _listener() -> None:
        try:
            sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            sock.bind(("", BEACON_PORT))
            while True:
                data, addr = sock.recvfrom(4096)
                try:
                    info = json.loads(data.decode("utf-8", errors="ignore"))
                    if info.get("app") == "spectre-drop" and info.get("host") != my_host:
                        peer_ip = addr[0]
                        _peers[peer_ip] = {
                            "ip": peer_ip,
                            "host": info.get("host", peer_ip),
                            "name": info.get("name", "Spectre PC"),
                            "port": int(info.get("port", 11435)),
                            "last_seen": time.time(),
                        }
                except Exception:
                    pass
        except Exception:
            pass

    threading.Thread(target=_broadcaster, daemon=True).start()
    threading.Thread(target=_listener, daemon=True).start()


def list_peers() -> dict[str, Any]:
    now = time.time()
    active = [p for p in _peers.values() if now - p["last_seen"] < 30]
    return {
        "local_ip": _local_ip(),
        "host": platform.node(),
        "peers": active,
        "messages": _nearby_messages[-50:],
    }


def receive_message(sender: str, text: str, from_ip: str = "") -> dict[str, Any]:
    entry = {
        "from": sender,
        "ip": from_ip,
        "text": text,
        "ts": datetime.datetime.now().strftime("%H:%M:%S"),
    }
    _nearby_messages.append(entry)
    return {"ok": True, "entry": entry}


def send_message_to_peer(peer_ip: str, peer_port: int, sender: str, text: str) -> dict[str, Any]:
    url = f"http://{peer_ip}:{peer_port}/api/nearby/receive-msg"
    req = urllib.request.Request(
        url,
        data=json.dumps({"sender": sender, "text": text}).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=8) as resp:
            if resp.status == 200:
                receive_message(f"Me -> {peer_ip}", text, _local_ip())
                return {"ok": True}
    except Exception as exc:
        return {"ok": False, "error": str(exc)}
    return {"ok": False, "error": "Peer unreachable"}


def receive_file(filename: str, content_b64: str) -> dict[str, Any]:
    drop_dir = Path.home() / "Downloads" / "SpectreDrop"
    drop_dir.mkdir(parents=True, exist_ok=True)
    safe_name = Path(filename).name
    dest = drop_dir / safe_name
    dest.write_bytes(base64.b64decode(content_b64))
    return {"ok": True, "saved_to": str(dest)}


def send_file_to_peer(peer_ip: str, peer_port: int, file_path: str) -> dict[str, Any]:
    src = Path(file_path).expanduser().resolve()
    if not src.is_file():
        return {"ok": False, "error": f"File not found: {src}"}
    b64 = base64.b64encode(src.read_bytes()).decode("ascii")
    url = f"http://{peer_ip}:{peer_port}/api/nearby/receive-file"
    req = urllib.request.Request(
        url,
        data=json.dumps({"filename": src.name, "content_b64": b64}).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except Exception as exc:
        return {"ok": False, "error": str(exc)}
