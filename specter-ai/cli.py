#!/usr/bin/env python3
"""Specter AI CLI — Control Specter OS's built-in AI from the terminal."""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

from config import PROVIDER_PRESETS, load_config, mask_key, save_config  # noqa: E402
from gateway import check_ollama, control_local_daemon, route_chat, run_server  # noqa: E402


def cmd_status(_args: argparse.Namespace) -> int:
    cfg = load_config()
    enabled = cfg.get("enabled", True)
    mode = cfg.get("mode", "hybrid")
    print(f"Specter AI Status : {'ON' if enabled else 'OFF'} (mode: {mode})")
    print(f"Local Model       : {cfg['local']['model']} ({cfg['local']['base_url']})")
    if enabled and mode != "off":
        ol = check_ollama(cfg["local"]["base_url"])
        if ol["online"]:
            names = ", ".join(m["name"] for m in ol["models"]) or "none pulled yet"
            print(f"Ollama Engine     : ONLINE (models: {names})")
        else:
            print("Ollama Engine     : OFFLINE")
    active = cfg["cloud"]["active_provider"]
    prov = cfg["cloud"]["providers"].get(active, {})
    key_str = mask_key(prov.get("api_key", "")) or "not set"
    print(f"Cloud Provider    : {active} | model={prov.get('model')} | key={key_str}")
    return 0


def cmd_toggle(enable: bool) -> int:
    cfg = load_config()
    cfg["enabled"] = enable
    cfg["mode"] = "hybrid" if enable and cfg.get("mode") == "off" else ("off" if not enable else cfg["mode"])
    save_config(cfg)
    daemon = control_local_daemon(enable)
    print(f"Specter AI turned {'ON' if enable else 'OFF'} (mode={cfg['mode']}, daemon={daemon}).")
    return 0


def cmd_mode(args: argparse.Namespace) -> int:
    cfg = load_config()
    cfg["mode"] = args.mode
    cfg["enabled"] = args.mode != "off"
    save_config(cfg)
    control_local_daemon(cfg["enabled"])
    print(f"Specter AI mode set to '{args.mode}' (enabled={cfg['enabled']}).")
    return 0


def cmd_key(args: argparse.Namespace) -> int:
    cfg = load_config()
    if args.provider not in cfg["cloud"]["providers"]:
        print(f"Unknown provider '{args.provider}'. Choose from: {', '.join(PROVIDER_PRESETS)}")
        return 1
    if args.action == "clear":
        cfg["cloud"]["providers"][args.provider]["api_key"] = ""
        save_config(cfg)
        print(f"Cleared API key for {args.provider}.")
        return 0
    if not args.api_key:
        print("Error: API key is required for 'set'.")
        return 1
    cfg["cloud"]["providers"][args.provider]["api_key"] = args.api_key.strip()
    cfg["cloud"]["active_provider"] = args.provider
    save_config(cfg)
    print(f"Saved API key for {args.provider} ({mask_key(args.api_key)}) and set as active cloud provider.")
    return 0


def cmd_ask(args: argparse.Namespace) -> int:
    prompt = " ".join(args.prompt).strip()
    if not prompt:
        print("Usage: specter-ai ask \"<your question>\"")
        return 1
    status, res = route_chat(
        messages=[{"role": "user", "content": prompt}],
        target=args.target,
        model_override=args.model,
    )
    if status == 200:
        print(f"[{res.get('backend')} | {res.get('model')}]\n")
        print(res.get("reply", ""))
        return 0
    print(f"Error ({status}): {res.get('error', res)}", file=sys.stderr)
    return 1


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="specter-ai", description="Specter OS AI Control CLI")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("status", help="Show Specter AI status, local models, and cloud config")
    sub.add_parser("on", help="Turn Specter AI master switch ON")
    sub.add_parser("off", help="Turn Specter AI master switch OFF (stops local AI daemon)")

    p_mode = sub.add_parser("mode", help="Set AI routing mode")
    p_mode.add_argument("mode", choices=["off", "local", "cloud", "hybrid"])

    p_key = sub.add_parser("key", help="Manage BYOK cloud API keys")
    p_key.add_argument("action", choices=["set", "clear"])
    p_key.add_argument("provider", choices=list(PROVIDER_PRESETS.keys()))
    p_key.add_argument("api_key", nargs="?", default="")

    p_ask = sub.add_parser("ask", help="Ask Specter AI from the terminal")
    p_ask.add_argument("--target", choices=["local", "cloud"], default=None)
    p_ask.add_argument("--model", default=None)
    p_ask.add_argument("prompt", nargs="+")

    p_serve = sub.add_parser("serve", help="Run the Specter AI Gateway server")
    p_serve.add_argument("--host", default="127.0.0.1")
    p_serve.add_argument("--port", type=int, default=11435)

    return parser


def main(argv: list[str] | None = None) -> int:
    parser = build_parser()
    args = parser.parse_args(argv)
    if args.command == "status":
        return cmd_status(args)
    if args.command == "on":
        return cmd_toggle(True)
    if args.command == "off":
        return cmd_toggle(False)
    if args.command == "mode":
        return cmd_mode(args)
    if args.command == "key":
        return cmd_key(args)
    if args.command == "ask":
        return cmd_ask(args)
    if args.command == "serve":
        ui_dir = HERE.parent / "specter-ui" / "web"
        run_server(host=args.host, port=args.port, ui_dir=ui_dir if ui_dir.exists() else None)
        return 0
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
