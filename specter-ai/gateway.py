"""Specter AI Local Gateway — Unified Local (Ollama) + Cloud (BYOK) Router with Master ON/OFF."""

from __future__ import annotations

import json
import ipaddress
import os
import platform
import shutil
import subprocess
import sys
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import urlsplit

# Support importing sibling modules regardless of invocation path
ROOT_DIR = Path(__file__).resolve().parent.parent
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))
if str(Path(__file__).resolve().parent) not in sys.path:
    sys.path.insert(0, str(Path(__file__).resolve().parent))

from config import (  # noqa: E402
    RECOMMENDED_LOCAL_MODELS,
    load_config,
    sanitize_config_for_ui,
    save_config,
)
from accounts import account_session_status, load_profile, save_profile, specter_cloud_auth  # noqa: E402
from aura import (  # noqa: E402
    add_reminder,
    decide_permission,
    get_aura_status,
    handle_aura_command,
    set_aura_settings,
    start_proactive_monitor,
    system_briefing,
)
from harness import (  # noqa: E402
    APPS_ROOT,
    create_project,
    get_project_tree,
    list_projects,
    read_project_file,
    run_agent_task,
    write_project_file,
)
from social import (  # noqa: E402
    add_contact,
    get_mail_state,
    get_social_state,
    list_gallery_images,
    send_mail,
    send_social_message,
)
from trading import (  # noqa: E402
    analyze_black_mamba,
    calculate_position,
    launch_or_install_mt5,
    load_trading_state,
    save_trading_account,
)
from web_access import format_search_context, web_fetch, web_search  # noqa: E402
from explorer import ai_file_search, create_folder, delete_item, list_directory, storage_overview  # noqa: E402
from downloader import list_downloads, start_download  # noqa: E402
from phonelink import (  # noqa: E402
    get_pc_clipboard,
    install_mobile_apk,
    list_android_devices,
    mirror_phone_screen,
    save_ai_voice_note,
    set_pc_clipboard,
    take_phone_screenshot,
    wireless_connect,
    wireless_pair,
)
from store import get_store_catalog, install_store_app, update_all_apps  # noqa: E402
from system_ops import (  # noqa: E402
    audio_set,
    audio_status,
    bluetooth_status,
    bluetooth_toggle,
    get_system_overview,
    get_desktop_preferences,
    launch_system_tool,
    power_action,
    set_wallpaper,
    toggle_desktop_icons,
    toggle_trackpad,
    wifi_connect,
    wifi_scan,
    wifi_toggle,
)
from crm import create_record, delete_record, list_records, update_record  # noqa: E402
from version import get_version  # noqa: E402


def _http_json(
    url: str,
    method: str = "GET",
    payload: dict[str, Any] | None = None,
    headers: dict[str, str] | None = None,
    timeout: int = 60,
) -> tuple[int, dict[str, Any]]:
    req_headers = {"Content-Type": "application/json", "User-Agent": "SpecterOS-AI/0.1"}
    if headers:
        req_headers.update(headers)
    body = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(url, data=body, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            return resp.status, json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        try:
            err_json = json.loads(raw)
        except Exception:
            err_json = {"error": raw or str(exc)}
        return exc.code, err_json
    except Exception as exc:
        return 502, {"error": str(exc)}


def check_ollama(base_url: str) -> dict[str, Any]:
    """Check if local Ollama engine is reachable and list installed models."""
    status, data = _http_json(f"{base_url.rstrip('/')}/api/tags", timeout=3)
    if status == 200 and isinstance(data, dict):
        models = [
            {
                "name": m.get("name", ""),
                "size_gb": round(m.get("size", 0) / (1024**3), 2),
                "modified_at": m.get("modified_at", ""),
            }
            for m in data.get("models", [])
        ]
        return {"online": True, "models": models}
    return {"online": False, "models": [], "error": data.get("error", "Ollama not running")}


def control_local_daemon(enable: bool) -> str:
    """Best-effort control of the local Ollama systemd service on Specter OS Linux."""
    if platform.system() != "Linux":
        return "skipped (non-Linux host)"
    if not shutil.which("systemctl"):
        return "skipped (no systemctl)"
    action = "start" if enable else "stop"
    try:
        res = subprocess.run(
            ["systemctl", action, "ollama"],
            capture_output=True,
            text=True,
            timeout=10,
        )
        return "ok" if res.returncode == 0 else (res.stderr.strip() or "requires privilege")
    except Exception as exc:
        return str(exc)


def route_chat(
    messages: list[dict[str, str]],
    target: str | None = None,
    model_override: str | None = None,
) -> tuple[int, dict[str, Any]]:
    """Route a chat request according to Specter AI's Master Switch & Mode."""
    cfg = load_config()
    if not cfg.get("enabled", True) or cfg.get("mode") == "off":
        return 503, {
            "error": "Specter AI is currently switched OFF. Turn it ON in Specter Control Center or via `specter-ai on`."
        }

    mode = cfg.get("mode", "hybrid")
    chosen = target or ("local" if mode == "local" else "cloud" if mode == "cloud" else "auto")

    system_prompt = cfg.get("system_prompt", "").strip()
    full_messages = list(messages)
    if system_prompt and (not full_messages or full_messages[0].get("role") != "system"):
        full_messages.insert(0, {"role": "system", "content": system_prompt})

    if chosen == "auto":
        ollama_state = check_ollama(cfg["local"]["base_url"])
        active_prov = cfg["cloud"]["active_provider"]
        has_cloud_key = bool(cfg["cloud"]["providers"].get(active_prov, {}).get("api_key"))
        if ollama_state["online"] and ollama_state["models"]:
            chosen = "local"
        elif has_cloud_key:
            chosen = "cloud"
        elif ollama_state["online"]:
            chosen = "local"
        else:
            return 503, {
                "error": (
                    "No AI backend ready. Start Ollama and pull a local model (e.g. `dolphin-mistral`), "
                    "or add a Cloud API key in Specter Control Center."
                )
            }

    if chosen == "local":
        base_url = cfg["local"]["base_url"].rstrip("/")
        model = model_override or cfg["local"]["model"]
        status, data = _http_json(
            f"{base_url}/api/chat",
            method="POST",
            payload={"model": model, "messages": full_messages, "stream": False},
            timeout=120,
        )
        if status == 200:
            reply = data.get("message", {}).get("content", "")
            return 200, {
                "backend": "local",
                "model": model,
                "reply": reply,
                "raw": data,
            }
        return status, {"backend": "local", "model": model, "error": data.get("error", data)}

    # Cloud BYOK routing
    active_prov = cfg["cloud"]["active_provider"]
    prov = cfg["cloud"]["providers"].get(active_prov)
    if not prov:
        return 400, {"error": f"Unknown cloud provider: {active_prov}"}
    api_key = prov.get("api_key", "").strip()
    if not api_key:
        return 401, {
            "error": f"No API key configured for '{active_prov}'. Add your key in Specter Control Center or via `specter-ai key set {active_prov} <KEY>`."
        }

    model = model_override or prov["model"]
    base_url = prov["base_url"].rstrip("/")
    protocol = prov.get("protocol", "openai")

    if protocol == "anthropic":
        sys_text = ""
        anth_msgs = []
        for m in full_messages:
            if m.get("role") == "system":
                sys_text += m.get("content", "") + "\n"
            else:
                anth_msgs.append({"role": m.get("role", "user"), "content": m.get("content", "")})
        status, data = _http_json(
            f"{base_url}/messages",
            method="POST",
            headers={
                "x-api-key": api_key,
                "anthropic-version": "2023-06-01",
            },
            payload={
                "model": model,
                "max_tokens": 2048,
                "system": sys_text.strip(),
                "messages": anth_msgs,
            },
            timeout=120,
        )
        if status == 200:
            blocks = data.get("content", [])
            reply = "".join(b.get("text", "") for b in blocks if b.get("type") == "text")
            return 200, {"backend": f"cloud:{active_prov}", "model": model, "reply": reply}
        return status, {"backend": f"cloud:{active_prov}", "error": data.get("error", data)}

    # OpenAI-compatible protocol (OpenAI, OpenRouter, Gemini OpenAI endpoint, Custom)
    headers = {"Authorization": f"Bearer {api_key}"}
    if active_prov == "openrouter":
        headers["HTTP-Referer"] = "https://specter-os.local"
        headers["X-Title"] = "Specter OS"
    status, data = _http_json(
        f"{base_url}/chat/completions",
        method="POST",
        headers=headers,
        payload={"model": model, "messages": full_messages},
        timeout=120,
    )
    if status == 200:
        choices = data.get("choices", [])
        reply = choices[0].get("message", {}).get("content", "") if choices else ""
        return 200, {"backend": f"cloud:{active_prov}", "model": model, "reply": reply}
    return status, {"backend": f"cloud:{active_prov}", "error": data.get("error", data)}


def get_bridge_status() -> dict[str, Any]:
    """Detect installed compatibility runtimes for Specter Bridge."""
    is_linux = platform.system() == "Linux"
    return {
        "os": platform.system(),
        "linux_native": {
            "available": is_linux,
            "flatpak": bool(shutil.which("flatpak")),
            "appimage": is_linux,
        },
        "android_waydroid": {
            "available": bool(shutil.which("waydroid")),
            "note": "Optional experimental runtime; requires a Wayland session, suitable Binder support, and an APK built for the host architecture.",
        },
        "windows_wine": {
            "available": bool(shutil.which("wine") or shutil.which("wine64")),
            "bottles": bool(shutil.which("bottles")),
            "note": "Wine compatibility varies by application; installation does not guarantee that a Windows app will run.",
        },
        "macos_darling": {
            "darling": bool(shutil.which("darling")),
            "note": "Experimental macOS compatibility only; support varies by application. This does not run iOS apps.",
        },
        "web_apps": {
            "available": bool(
                shutil.which("chromium")
                or shutil.which("google-chrome")
                or shutil.which("firefox")
                or shutil.which("epiphany")
            ),
            "note": "Progressive web apps are web apps, not macOS or iOS apps.",
        },
    }


def make_handler(ui_dir: Path | None = None):
    class SpecterGatewayHandler(BaseHTTPRequestHandler):
        def log_message(self, format: str, *args: Any) -> None:
            return  # Keep terminal clean

        def _send_json(self, status: int, data: dict[str, Any]) -> None:
            raw = json.dumps(data).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            origin = self.headers.get("Origin")
            if origin and self._request_is_local():
                self.send_header("Access-Control-Allow-Origin", origin)
                self.send_header("Vary", "Origin")
                self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
                self.send_header("Access-Control-Allow-Methods", "GET, POST, PATCH, DELETE, OPTIONS")
            self.end_headers()
            self.wfile.write(raw)

        def _request_is_local(self) -> bool:
            try:
                if not ipaddress.ip_address(self.client_address[0]).is_loopback:
                    return False
            except ValueError:
                return False
            host = self.headers.get("Host", "")
            host_parts = urlsplit(f"//{host}")
            if host_parts.hostname not in {"localhost", "127.0.0.1", "::1"}:
                return False
            origin = self.headers.get("Origin")
            if not origin:
                return True
            origin_parts = urlsplit(origin)
            return origin_parts.scheme == "http" and origin_parts.netloc.casefold() == host.casefold()

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0:
                return {}
            raw = self.rfile.read(length).decode("utf-8", errors="replace")
            return json.loads(raw) if raw.strip() else {}

        def do_OPTIONS(self) -> None:
            if not self._request_is_local():
                self._send_json(403, {"error": "Only same-origin local requests are allowed."})
                return
            self._send_json(200, {"ok": True})

        def do_GET(self) -> None:
            if not self._request_is_local():
                self._send_json(403, {"error": "Specter Control Center accepts local requests only."})
                return
            path = self.path.split("?", 1)[0]

            if path == "/api/status":
                cfg = load_config()
                ollama = (
                    check_ollama(cfg["local"]["base_url"])
                    if cfg.get("enabled", True) and cfg.get("mode") != "off"
                    else {"online": False, "models": [], "paused": True}
                )
                self._send_json(
                    200,
                    {
                        "os_name": "Specter OS",
                        "version": get_version(),
                        "edition": "Developer & Student Edition",
                        "config": sanitize_config_for_ui(cfg),
                        "ollama": ollama,
                        "recommended_models": RECOMMENDED_LOCAL_MODELS,
                        "bridge": get_bridge_status(),
                        "system": get_system_overview(),
                        "desktop": get_desktop_preferences(),
                        "audio": audio_status(),
                        "profile": load_profile(),
                        "studio_apps": list_projects(),
                        "trading": load_trading_state(),
                    },
                )
                return

            if path == "/api/health":
                self._send_json(200, {"status": "ok"})
                return

            if path == "/api/trading/state":
                self._send_json(200, load_trading_state())
                return

            if path == "/api/social/state":
                self._send_json(200, get_social_state())
                return

            if path == "/api/mail/state":
                self._send_json(200, get_mail_state())
                return

            if path == "/api/gallery/list":
                self._send_json(200, {"images": list_gallery_images()})
                return

            if path == "/api/store/catalog":
                from urllib.parse import parse_qs, urlparse
                qs = parse_qs(urlparse(self.path).query)
                self._send_json(200, get_store_catalog(qs.get("category", ["All"])[0], qs.get("q", [""])[0]))
                return

            if path == "/api/explorer/list":
                from urllib.parse import parse_qs, urlparse
                qs = parse_qs(urlparse(self.path).query)
                self._send_json(200, list_directory(qs.get("path", [""])[0]))
                return

            if path == "/api/explorer/storage":
                self._send_json(200, storage_overview())
                return

            if path == "/api/explorer/search":
                from urllib.parse import parse_qs, urlparse
                qs = parse_qs(urlparse(self.path).query)
                self._send_json(200, ai_file_search(qs.get("q", [""])[0]))
                return

            if path == "/api/aura/status":
                self._send_json(200, get_aura_status())
                return

            if path == "/api/aura/briefing":
                self._send_json(200, system_briefing())
                return

            if path == "/api/downloads/list":
                self._send_json(200, {"downloads": list_downloads()})
                return

            if path == "/api/phone/devices":
                self._send_json(200, list_android_devices())
                return

            if path == "/api/clipboard/get":
                self._send_json(200, get_pc_clipboard())
                return

            if path == "/api/gallery/file":
                from urllib.parse import parse_qs, urlparse
                qs = parse_qs(urlparse(self.path).query)
                img_path = Path(qs.get("path", [""])[0]).resolve()
                allowed_roots = [
                    (Path.home() / "Pictures").resolve(),
                    (Path.home() / "Downloads").resolve(),
                    (Path.home() / "Desktop").resolve(),
                ]
                if img_path.is_file() and any(str(img_path).startswith(str(r)) for r in allowed_roots):
                    data = img_path.read_bytes()
                    ext = img_path.suffix.lower()
                    ctype = {
                        ".png": "image/png",
                        ".jpg": "image/jpeg",
                        ".jpeg": "image/jpeg",
                        ".webp": "image/webp",
                        ".gif": "image/gif",
                        ".svg": "image/svg+xml",
                    }.get(ext, "application/octet-stream")
                    self.send_response(200)
                    self.send_header("Content-Type", ctype)
                    self.send_header("Content-Length", str(len(data)))
                    self.end_headers()
                    self.wfile.write(data)
                    return
                self._send_json(404, {"error": "Image not found"})
                return

            if path == "/api/studio/tree":
                from urllib.parse import parse_qs, urlparse
                slug = parse_qs(urlparse(self.path).query).get("slug", [""])[0]
                self._send_json(200, get_project_tree(slug))
                return

            if path == "/api/studio/file":
                from urllib.parse import parse_qs, urlparse
                qs = parse_qs(urlparse(self.path).query)
                self._send_json(200, read_project_file(qs.get("slug", [""])[0], qs.get("path", [""])[0]))
                return

            if path == "/api/system/wifi":
                self._send_json(200, wifi_scan())
                return

            if path == "/api/system/bluetooth":
                self._send_json(200, bluetooth_status())
                return

            if path == "/api/system/audio":
                self._send_json(200, audio_status())
                return

            if path == "/api/studio/apps":
                self._send_json(200, {"apps": list_projects()})
                return

            if path == "/api/account/profile":
                self._send_json(200, {"profile": load_profile()})
                return

            if path == "/api/account/session":
                self._send_json(200, account_session_status())
                return

            if path.startswith("/api/crm/"):
                entity = path.removeprefix("/api/crm/")
                status, result = list_records(entity)
                self._send_json(status, result)
                return

            # Serve Specter Studio generated web apps at /apps/<slug>/<file>
            if path.startswith("/apps/"):
                rel = path[len("/apps/"):]
                target_file = (APPS_ROOT / rel).resolve()
                if str(target_file).startswith(str(APPS_ROOT.resolve())) and target_file.is_file():
                    content = target_file.read_bytes()
                    ctype = "text/html; charset=utf-8"
                    if target_file.suffix == ".css":
                        ctype = "text/css; charset=utf-8"
                    elif target_file.suffix == ".js":
                        ctype = "application/javascript; charset=utf-8"
                    elif target_file.suffix == ".json":
                        ctype = "application/json; charset=utf-8"
                    self.send_response(200)
                    self.send_header("Content-Type", ctype)
                    self.send_header("Content-Length", str(len(content)))
                    self.end_headers()
                    self.wfile.write(content)
                    return

            # Serve Specter Control Center UI static files if configured
            if ui_dir and ui_dir.exists():
                rel = "index.html" if path in ("/", "") else path.lstrip("/")
                target_file = (ui_dir / rel).resolve()
                if str(target_file).startswith(str(ui_dir.resolve())) and target_file.is_file():
                    content = target_file.read_bytes()
                    ctype = "text/html; charset=utf-8"
                    if target_file.suffix == ".css":
                        ctype = "text/css; charset=utf-8"
                    elif target_file.suffix == ".js":
                        ctype = "application/javascript; charset=utf-8"
                    elif target_file.suffix == ".svg":
                        ctype = "image/svg+xml"
                    elif target_file.suffix == ".png":
                        ctype = "image/png"
                    elif target_file.suffix in (".jpg", ".jpeg"):
                        ctype = "image/jpeg"
                    elif target_file.suffix == ".webp":
                        ctype = "image/webp"
                    elif target_file.suffix == ".json":
                        ctype = "application/json; charset=utf-8"
                    elif target_file.suffix == ".ico":
                        ctype = "image/x-icon"
                    self.send_response(200)
                    self.send_header("Content-Type", ctype)
                    self.send_header("Content-Length", str(len(content)))
                    self.end_headers()
                    self.wfile.write(content)
                    return

            self._send_json(404, {"error": f"Not found: {path}"})

        def do_POST(self) -> None:
            if not self._request_is_local():
                self._send_json(403, {"error": "Specter Control Center accepts local requests only."})
                return
            path = self.path.split("?", 1)[0]
            try:
                body = self._read_json()
            except Exception as exc:
                self._send_json(400, {"error": f"Invalid JSON: {exc}"})
                return

            if path == "/api/toggle":
                cfg = load_config()
                enabled = bool(body.get("enabled", not cfg.get("enabled", True)))
                cfg["enabled"] = enabled
                if not enabled:
                    cfg["mode"] = "off"
                elif cfg.get("mode") == "off":
                    cfg["mode"] = "hybrid"
                save_config(cfg)
                daemon_note = control_local_daemon(enabled)
                self._send_json(
                    200,
                    {
                        "enabled": cfg["enabled"],
                        "mode": cfg["mode"],
                        "daemon": daemon_note,
                    },
                )
                return

            if path == "/api/config":
                cfg = load_config()
                if "mode" in body and body["mode"] in ("off", "local", "cloud", "hybrid"):
                    cfg["mode"] = body["mode"]
                    cfg["enabled"] = body["mode"] != "off"
                if "enabled" in body:
                    cfg["enabled"] = bool(body["enabled"])
                    if not cfg["enabled"]:
                        cfg["mode"] = "off"
                if "local_model" in body and body["local_model"]:
                    cfg["local"]["model"] = str(body["local_model"]).strip()
                if "local_base_url" in body and body["local_base_url"]:
                    cfg["local"]["base_url"] = str(body["local_base_url"]).strip()
                if "active_provider" in body and body["active_provider"] in cfg["cloud"]["providers"]:
                    cfg["cloud"]["active_provider"] = body["active_provider"]
                if "provider_update" in body and isinstance(body["provider_update"], dict):
                    pu = body["provider_update"]
                    pname = pu.get("provider")
                    if pname in cfg["cloud"]["providers"]:
                        if pu.get("api_key"):
                            cfg["cloud"]["providers"][pname]["api_key"] = str(pu["api_key"]).strip()
                        if pu.get("clear_key"):
                            cfg["cloud"]["providers"][pname]["api_key"] = ""
                        if pu.get("model"):
                            cfg["cloud"]["providers"][pname]["model"] = str(pu["model"]).strip()
                        if pu.get("base_url"):
                            cfg["cloud"]["providers"][pname]["base_url"] = str(pu["base_url"]).strip()
                save_config(cfg)
                self._send_json(200, {"ok": True, "config": sanitize_config_for_ui(cfg)})
                return

            if path in ("/api/chat", "/v1/chat/completions"):
                messages = list(body.get("messages", []))
                if not messages and body.get("prompt"):
                    messages = [{"role": "user", "content": str(body["prompt"])}]
                if not messages:
                    self._send_json(400, {"error": "Missing 'messages' or 'prompt'"})
                    return
                # Optional live Internet Web Search grounding when connected to Wi-Fi
                if body.get("web_search"):
                    last_user = next((m.get("content", "") for m in reversed(messages) if m.get("role") == "user"), "")
                    ctx = format_search_context(str(last_user))
                    if ctx:
                        messages = [
                            {"role": "system", "content": f"Use these live internet search results to answer accurately:\n\n{ctx}"},
                            *messages,
                        ]
                status, result = route_chat(
                    messages=messages,
                    target=body.get("target"),
                    model_override=body.get("model"),
                )
                if path == "/v1/chat/completions" and status == 200:
                    self._send_json(
                        200,
                        {
                            "id": "specter-chat",
                            "object": "chat.completion",
                            "model": result.get("model", "specter"),
                            "choices": [
                                {
                                    "index": 0,
                                    "message": {"role": "assistant", "content": result.get("reply", "")},
                                    "finish_reason": "stop",
                                }
                            ],
                        },
                    )
                    return
                self._send_json(status, result)
                return

            if path == "/api/models/pull":
                cfg = load_config()
                if not cfg.get("enabled", True):
                    self._send_json(503, {"error": "Turn Specter AI ON before pulling models."})
                    return
                model_name = str(body.get("model", "")).strip()
                if not model_name:
                    self._send_json(400, {"error": "Model name is required."})
                    return
                base_url = cfg["local"]["base_url"].rstrip("/")
                status, data = _http_json(
                    f"{base_url}/api/pull",
                    method="POST",
                    payload={"name": model_name, "stream": False},
                    timeout=600,
                )
                self._send_json(status, data)
                return

            if path == "/api/system/wifi/connect":
                res = wifi_connect(str(body.get("ssid", "")), str(body.get("password", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/wifi/toggle":
                res = wifi_toggle(bool(body.get("enabled", True)))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/bluetooth/toggle":
                res = bluetooth_toggle(bool(body.get("enabled", True)))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/audio":
                res = audio_set(volume_pct=body.get("volume_pct"), mute=body.get("mute"))
                self._send_json(200, res)
                return

            if path == "/api/system/trackpad":
                res = toggle_trackpad(
                    tap_to_click=body.get("tap_to_click"),
                    natural_scroll=body.get("natural_scroll"),
                )
                self._send_json(200, res)
                return

            if path == "/api/system/power":
                res = power_action(str(body.get("action", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/launch":
                res = launch_system_tool(str(body.get("tool", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/studio/build":
                prompt = str(body.get("prompt", "")).strip()
                if not prompt:
                    self._send_json(400, {"error": "Describe the app or task for Specter Studio Agent."})
                    return
                status, res = run_agent_task(
                    prompt=prompt,
                    route_chat_fn=route_chat,
                    project_slug=body.get("slug"),
                )
                self._send_json(status, res)
                return

            if path == "/api/studio/create":
                self._send_json(200, create_project(str(body.get("name", "new-project"))))
                return

            if path == "/api/studio/file":
                self._send_json(
                    200,
                    write_project_file(
                        str(body.get("slug", "")),
                        str(body.get("path", "")),
                        str(body.get("content", "")),
                    ),
                )
                return

            if path == "/api/trading/account":
                self._send_json(
                    200,
                    save_trading_account(
                        broker=str(body.get("broker", "Deriv")),
                        server=str(body.get("server", "Deriv-Demo")),
                        login=str(body.get("login", "")),
                        mode=str(body.get("mode", "Demo")),
                        label=str(body.get("label", "")),
                    ),
                )
                return

            if path == "/api/trading/calc":
                res = calculate_position(
                    balance=float(body.get("balance", 1000)),
                    risk_pct=float(body.get("risk_pct", 1.0)),
                    entry=float(body.get("entry", 1.1000)),
                    stop_loss=float(body.get("stop_loss", 1.0950)),
                    take_profit=float(body.get("take_profit", 1.1100)),
                    instrument=str(body.get("instrument", "EURUSD")),
                )
                self._send_json(200, res)
                return

            if path == "/api/trading/mt5":
                res = launch_or_install_mt5()
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/trading/analyze":
                res = analyze_black_mamba(
                    symbol=str(body.get("symbol", "XAUUSD")),
                    candles=body.get("candles"),
                    balance=float(body.get("balance", 1000.0)),
                    risk_per_trade=float(body.get("risk_per_trade", 1.0)),
                    min_confidence=int(body.get("min_confidence", 72)),
                )
                self._send_json(200, res)
                return

            if path == "/api/trading/ai-assist":
                symbol = str(body.get("symbol", "XAUUSD"))
                balance = float(body.get("balance", 1000.0))
                risk_pct = float(body.get("risk_per_trade", 1.0))
                question = str(body.get("question", "")).strip() or f"Analyze {symbol} setup and recommend disciplined entry, SL, TP, and risk plan."
                bm = analyze_black_mamba(symbol=symbol, balance=balance, risk_per_trade=risk_pct)
                web_ctx = format_search_context(f"{symbol} forex market news today") if body.get("web_search", True) else ""
                prompt = (
                    f"You are the Wall Street Edge Black Mamba AI Trading Co-Pilot inside Specter OS.\n"
                    f"Black Mamba Brain Telemetry:\n{json.dumps(bm, indent=2)}\n\n"
                    f"{web_ctx}\n\n"
                    f"User Request: {question}\n"
                    f"Give a concise, actionable trade plan (bias, entry zone, stop loss, take profit, lot sizing for {bm['risk']['tier']} tier, and invalidation)."
                )
                status, ai_res = route_chat(messages=[{"role": "user", "content": prompt}])
                self._send_json(status, {"black_mamba": bm, "ai": ai_res, "error": ai_res.get("error")})
                return

            if path == "/api/web/search":
                self._send_json(200, web_search(str(body.get("query", ""))))
                return

            if path == "/api/web/fetch":
                self._send_json(200, web_fetch(str(body.get("url", ""))))
                return

            if path == "/api/store/install":
                res = install_store_app(str(body.get("id", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/store/update-all":
                res = update_all_apps()
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/explorer/mkdir":
                res = create_folder(str(body.get("path", "")), str(body.get("name", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/explorer/delete":
                res = delete_item(str(body.get("path", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/wallpaper":
                res = set_wallpaper(str(body.get("path", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/system/desktop-icons":
                res = toggle_desktop_icons(bool(body.get("show", True)))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/aura/settings":
                res = set_aura_settings(mode=body.get("mode"), require_permission=body.get("require_permission"))
                self._send_json(200, res)
                return

            if path == "/api/aura/command":
                text = str(body.get("text", "")).strip()
                if not text:
                    self._send_json(400, {"error": "Command text is required."})
                    return
                status, res = handle_aura_command(text, route_chat)
                self._send_json(status, res)
                return

            if path == "/api/aura/permission":
                res = decide_permission(str(body.get("id", "")), bool(body.get("approve", False)))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/aura/reminder":
                res = add_reminder(str(body.get("text", "")), float(body.get("minutes", 5)))
                self._send_json(200, res)
                return

            if path == "/api/downloads/start":
                res = start_download(str(body.get("url", "")), str(body.get("mode", "file")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/phone/pair":
                res = wireless_pair(str(body.get("host_port", "")), str(body.get("code", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/phone/connect":
                res = wireless_connect(str(body.get("host_port", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/phone/install-apk":
                res = install_mobile_apk(str(body.get("serial", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/phone/mirror":
                res = mirror_phone_screen(str(body.get("serial", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/phone/screenshot":
                res = take_phone_screenshot(str(body.get("serial", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/clipboard/set":
                res = set_pc_clipboard(str(body.get("text", "")))
                self._send_json(200, res)
                return

            if path == "/api/notes/voice-ai":
                text = str(body.get("text", "")).strip()
                if not text:
                    self._send_json(400, {"error": "Voice note transcript required."})
                    return
                status, res = save_ai_voice_note(text, route_chat)
                self._send_json(status, res)
                return

            if path == "/api/social/contact":
                res = add_contact(str(body.get("handle", "")), str(body.get("name", "")))
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/social/send":
                prof = load_profile()
                res = send_social_message(
                    str(body.get("to", "")),
                    str(body.get("text", "")),
                    sender=prof.get("display_name", "Me"),
                )
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/mail/send":
                prof = load_profile()
                res = send_mail(
                    str(body.get("to", "")),
                    str(body.get("subject", "")),
                    str(body.get("body", "")),
                    sender=prof.get("email") or "you@specter-os.local",
                )
                self._send_json(200 if res.get("ok") else 400, res)
                return

            if path == "/api/account/profile":
                res = save_profile(
                    display_name=str(body.get("display_name", "Specter User")),
                    email=str(body.get("email", "")),
                    account_type=str(body["account_type"]) if body.get("account_type") else None,
                    mark_setup_complete=bool(body.get("mark_setup_complete", True)),
                )
                self._send_json(200, res)
                return

            if path == "/api/account/auth":
                status, res = specter_cloud_auth(
                    action=str(body.get("action", "signin")),
                    email=str(body.get("email", "")),
                    password=str(body.get("password", "")),
                    display_name=str(body.get("display_name", "")),
                )
                self._send_json(status, res)
                return

            if path == "/api/account/logout":
                status, res = specter_cloud_auth(action="logout")
                self._send_json(status, res)
                return

            if path.startswith("/api/crm/"):
                parts = path.strip("/").split("/")
                if len(parts) == 3:
                    status, res = create_record(parts[2], body)
                elif len(parts) == 4:
                    status, res = update_record(parts[2], parts[3], body)
                else:
                    status, res = 404, {"error": "Unknown CRM route."}
                self._send_json(status, res)
                return

            self._send_json(404, {"error": f"Not found: {path}"})

        def do_DELETE(self) -> None:
            if not self._request_is_local():
                self._send_json(403, {"error": "Specter Control Center accepts local requests only."})
                return
            path = self.path.split("?", 1)[0]
            parts = path.strip("/").split("/")
            if len(parts) == 4 and parts[:2] == ["api", "crm"]:
                status, result = delete_record(parts[2], parts[3])
                self._send_json(status, result)
                return
            self._send_json(404, {"error": f"Not found: {path}"})

        def do_PATCH(self) -> None:
            if not self._request_is_local():
                self._send_json(403, {"error": "Specter Control Center accepts local requests only."})
                return
            path = self.path.split("?", 1)[0]
            parts = path.strip("/").split("/")
            if len(parts) != 4 or parts[:2] != ["api", "crm"]:
                self._send_json(404, {"error": f"Not found: {path}"})
                return
            try:
                body = self._read_json()
            except Exception as exc:
                self._send_json(400, {"error": f"Invalid JSON: {exc}"})
                return
            status, result = update_record(parts[2], parts[3], body)
            self._send_json(status, result)

    return SpecterGatewayHandler


def run_server(host: str = "127.0.0.1", port: int = 11435, ui_dir: Path | None = None) -> None:
    """Start the local-only Specter AI Gateway and Control Center."""
    start_proactive_monitor()
    server = ThreadingHTTPServer((host, port), make_handler(ui_dir=ui_dir))
    print(f"Spectre OS Gateway listening on http://{host}:{port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down Specter AI Gateway.")
    finally:
        server.server_close()


if __name__ == "__main__":
    default_ui = ROOT_DIR / "specter-ui" / "web"
    port = int(os.environ.get("SPECTER_AI_PORT", "11435"))
    host = os.environ.get("SPECTER_AI_HOST", "127.0.0.1")
    run_server(host=host, port=port, ui_dir=default_ui if default_ui.exists() else None)
