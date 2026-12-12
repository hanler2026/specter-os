"""Specter AI Local Gateway — Unified Local (Ollama) + Cloud (BYOK) Router with Master ON/OFF."""

from __future__ import annotations

import json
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
            "note": "Runs Android APKs (e.g., WhatsApp) natively on Wayland.",
        },
        "windows_wine": {
            "available": bool(shutil.which("wine") or shutil.which("wine64")),
            "bottles": bool(shutil.which("bottles")),
            "note": "Runs Windows .exe and .msi applications in isolated Specter prefixes.",
        },
        "apple_compat": {
            "darling": bool(shutil.which("darling")),
            "pwa_browser": bool(
                shutil.which("chromium")
                or shutil.which("google-chrome")
                or shutil.which("firefox")
                or shutil.which("epiphany")
            ),
            "note": "Experimental macOS CLI via Darling; iOS/macOS web apps via PWA wrappers.",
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
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
            self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
            self.end_headers()
            self.wfile.write(raw)

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            if length <= 0:
                return {}
            raw = self.rfile.read(length).decode("utf-8", errors="replace")
            return json.loads(raw) if raw.strip() else {}

        def do_OPTIONS(self) -> None:
            self._send_json(200, {"ok": True})

        def do_GET(self) -> None:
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
                        "version": "0.1.0-dev",
                        "edition": "Developer & Student Edition",
                        "config": sanitize_config_for_ui(cfg),
                        "ollama": ollama,
                        "recommended_models": RECOMMENDED_LOCAL_MODELS,
                        "bridge": get_bridge_status(),
                    },
                )
                return

            if path == "/api/health":
                self._send_json(200, {"status": "ok"})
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
                    self.send_response(200)
                    self.send_header("Content-Type", ctype)
                    self.send_header("Content-Length", str(len(content)))
                    self.end_headers()
                    self.wfile.write(content)
                    return

            self._send_json(404, {"error": f"Not found: {path}"})

        def do_POST(self) -> None:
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
                messages = body.get("messages", [])
                if not messages and body.get("prompt"):
                    messages = [{"role": "user", "content": str(body["prompt"])}]
                if not messages:
                    self._send_json(400, {"error": "Missing 'messages' or 'prompt'"})
                    return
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

            self._send_json(404, {"error": f"Not found: {path}"})

    return SpecterGatewayHandler


def run_server(host: str = "127.0.0.1", port: int = 11435, ui_dir: Path | None = None) -> None:
    """Start the Specter AI Gateway HTTP server."""
    server = ThreadingHTTPServer((host, port), make_handler(ui_dir=ui_dir))
    print(f"Specter AI Gateway listening on http://{host}:{port}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down Specter AI Gateway.")
    finally:
        server.server_close()


if __name__ == "__main__":
    default_ui = ROOT_DIR / "specter-ui" / "web"
    port = int(os.environ.get("SPECTER_AI_PORT", "11435"))
    run_server(port=port, ui_dir=default_ui if default_ui.exists() else None)
