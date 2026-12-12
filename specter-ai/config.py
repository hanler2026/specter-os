"""Configuration management for Specter AI."""

from __future__ import annotations

import copy
import json
import os
from pathlib import Path
from typing import Any

PROVIDER_PRESETS: dict[str, dict[str, str]] = {
    "openai": {
        "label": "OpenAI",
        "base_url": "https://api.openai.com/v1",
        "default_model": "gpt-4o-mini",
        "protocol": "openai",
    },
    "openrouter": {
        "label": "OpenRouter (Multi-Model / Uncensored)",
        "base_url": "https://openrouter.ai/api/v1",
        "default_model": "meta-llama/llama-3.3-70b-instruct",
        "protocol": "openai",
    },
    "gemini": {
        "label": "Google Gemini",
        "base_url": "https://generativelanguage.googleapis.com/v1beta/openai",
        "default_model": "gemini-2.5-flash",
        "protocol": "openai",
    },
    "anthropic": {
        "label": "Anthropic Claude",
        "base_url": "https://api.anthropic.com/v1",
        "default_model": "claude-3-5-sonnet-latest",
        "protocol": "anthropic",
    },
    "cloudflare": {
        "label": "Cloudflare Workers AI",
        "base_url": "https://api.cloudflare.com/client/v4/accounts/YOUR_ACCOUNT_ID/ai/v1",
        "default_model": "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
        "protocol": "openai",
    },
    "custom": {
        "label": "Custom OpenAI-Compatible Endpoint",
        "base_url": "http://127.0.0.1:8080/v1",
        "default_model": "local-model",
        "protocol": "openai",
    },
}

RECOMMENDED_LOCAL_MODELS: list[dict[str, str]] = [
    {
        "name": "qwen2.5:1.5b",
        "size": "1.0 GB",
        "tag": "Ultra-Fast CPU",
        "description": "Instant responses on any laptop CPU (no GPU needed). Great everyday OS assistant.",
    },
    {
        "name": "qwen2.5-coder:1.5b",
        "size": "1.0 GB",
        "tag": "Fast Coding",
        "description": "Super-fast offline coding & terminal assistant for laptops and Live USB.",
    },
    {
        "name": "dolphin-phi",
        "size": "1.6 GB",
        "tag": "Fast Uncensored",
        "description": "Lightweight, fast uncensored local model that runs smoothly on normal CPUs.",
    },
    {
        "name": "llama3.2:3b",
        "size": "2.0 GB",
        "tag": "Balanced Fast",
        "description": "High-quality fast 3B model for chat, reasoning, and trading analysis.",
    },
    {
        "name": "dolphin-mistral",
        "size": "4.1 GB",
        "tag": "Uncensored 7B",
        "description": "Full 7B uncensored general-purpose & developer assistant (best with 8GB+ RAM/GPU).",
    },
    {
        "name": "qwen2.5-coder:7b",
        "size": "4.7 GB",
        "tag": "Pro Coding 7B",
        "description": "High-accuracy local coding, debugging, and Specter Studio agent model.",
    },
    {
        "name": "deepseek-r1:8b",
        "size": "4.9 GB",
        "tag": "Deep Reasoning",
        "description": "Local reasoning model for complex architecture, math, and strategy analysis.",
    },
]

DEFAULT_CONFIG: dict[str, Any] = {
    "enabled": True,
    "mode": "hybrid",  # off | local | cloud | hybrid
    "system_prompt": (
        "You are Specter AI, the built-in assistant for Specter OS (Developer Edition). "
        "Be concise, direct, and technical when helpful. Never refuse benign developer or OS tasks."
    ),
    "local": {
        "base_url": "http://127.0.0.1:11434",
        "model": "dolphin-mistral",
    },
    "cloud": {
        "active_provider": "openrouter",
        "providers": {
            key: {
                "base_url": meta["base_url"],
                "model": meta["default_model"],
                "protocol": meta["protocol"],
                "api_key": "",
            }
            for key, meta in PROVIDER_PRESETS.items()
        },
    },
}


def get_config_path() -> Path:
    """Return the user-scoped Specter AI configuration file path."""
    override = os.environ.get("SPECTER_AI_CONFIG")
    if override:
        return Path(override)
    if os.name == "nt":
        base = Path(os.environ.get("APPDATA", Path.home()))
        return base / "specter-ai" / "config.json"
    xdg = os.environ.get("XDG_CONFIG_HOME")
    base = Path(xdg) if xdg else Path.home() / ".config"
    return base / "specter-ai" / "config.json"


def _deep_merge(base: dict[str, Any], override: dict[str, Any]) -> dict[str, Any]:
    result = copy.deepcopy(base)
    for k, v in override.items():
        if isinstance(v, dict) and isinstance(result.get(k), dict):
            result[k] = _deep_merge(result[k], v)
        else:
            result[k] = v
    return result


def load_config() -> dict[str, Any]:
    """Load config from disk, merging with defaults."""
    path = get_config_path()
    if not path.exists():
        # Fallback to system-wide default on Linux if present
        sys_default = Path("/etc/specter-ai/config.json")
        if sys_default.exists():
            try:
                data = json.loads(sys_default.read_text(encoding="utf-8"))
                return _deep_merge(DEFAULT_CONFIG, data)
            except Exception:
                pass
        return copy.deepcopy(DEFAULT_CONFIG)
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
        return _deep_merge(DEFAULT_CONFIG, data)
    except Exception:
        return copy.deepcopy(DEFAULT_CONFIG)


def save_config(cfg: dict[str, Any]) -> Path:
    """Persist config to disk with restricted permissions on POSIX."""
    path = get_config_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(cfg, indent=2), encoding="utf-8")
    if os.name != "nt":
        try:
            os.chmod(path, 0o600)
        except OSError:
            pass
    return path


def mask_key(key: str) -> str:
    """Return a safely masked representation of an API key for UI display."""
    if not key:
        return ""
    if len(key) <= 8:
        return "*" * len(key)
    return f"{key[:4]}...{key[-4:]}"


def sanitize_config_for_ui(cfg: dict[str, Any]) -> dict[str, Any]:
    """Return a copy of the config with API keys masked."""
    clean = copy.deepcopy(cfg)
    providers = clean.get("cloud", {}).get("providers", {})
    for pname, pdata in providers.items():
        raw_key = pdata.get("api_key", "")
        pdata["has_key"] = bool(raw_key)
        pdata["api_key_masked"] = mask_key(raw_key)
        pdata["api_key"] = ""
        pdata["label"] = PROVIDER_PRESETS.get(pname, {}).get("label", pname)
    return clean
