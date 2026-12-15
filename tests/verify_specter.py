"""Automated verification suite for Specter OS core components."""

from __future__ import annotations

import json
import os
import subprocess
import sys
import tempfile
import threading
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path
from unittest.mock import patch

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "specter-ai"))

from gateway import make_handler  # noqa: E402
import system_ops  # noqa: E402


def _req(url: str, method: str = "GET", body: dict | None = None) -> tuple[int, str]:
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        url,
        data=data,
        headers={"Content-Type": "application/json"},
        method=method,
    )
    try:
        with urllib.request.urlopen(req, timeout=5) as resp:
            return resp.status, resp.read().decode("utf-8")
    except urllib.error.HTTPError as exc:
        return exc.code, exc.read().decode("utf-8")


def main() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        os.environ["SPECTER_AI_CONFIG"] = str(Path(tmp) / "config.json")
        isolated_user_config = str(Path(tmp) / "user-config")
        os.environ["APPDATA"] = isolated_user_config
        os.environ["XDG_CONFIG_HOME"] = isolated_user_config

        # 1. Start Gateway + Liquid Glass UI on an ephemeral local port
        ui_dir = ROOT / "specter-ui" / "web"
        server = ThreadingHTTPServer(("127.0.0.1", 0), make_handler(ui_dir=ui_dir))
        port = server.server_address[1]
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()

        try:
            base = f"http://127.0.0.1:{port}"

            # Check UI HTML/CSS/JS serving
            code, html = _req(f"{base}/")
            assert code == 200 and "Specter OS" in html, f"UI index failed: {code}"

            code, css = _req(f"{base}/styles.css")
            assert code == 200 and "backdrop-filter" in css, f"UI css failed: {code}"

            # Check API status
            code, raw = _req(f"{base}/api/status")
            assert code == 200, f"Status failed: {code}"
            status_data = json.loads(raw)
            assert status_data["os_name"] == "Specter OS"
            assert status_data["config"]["enabled"] is True

            # Check Master AI OFF switch blocks chat requests with 503
            code, raw = _req(f"{base}/api/toggle", method="POST", body={"enabled": False})
            assert code == 200 and json.loads(raw)["enabled"] is False

            code, raw = _req(f"{base}/api/chat", method="POST", body={"prompt": "Hello"})
            assert code == 503, f"Expected 503 when AI is OFF, got {code}: {raw}"

            # Turn AI back ON and save a masked BYOK API key
            code, _ = _req(f"{base}/api/toggle", method="POST", body={"enabled": True})
            assert code == 200

            code, raw = _req(
                f"{base}/api/config",
                method="POST",
                body={
                    "active_provider": "openai",
                    "provider_update": {"provider": "openai", "api_key": "sk-test-1234567890abcd"},
                },
            )
            assert code == 200
            prov = json.loads(raw)["config"]["cloud"]["providers"]["openai"]
            assert prov["has_key"] is True
            assert prov["api_key"] == ""  # Raw key must never be leaked back to UI
            assert prov["api_key_masked"] == "sk-t...abcd"
        finally:
            server.shutdown()
            server.server_close()

        # 2. Verify specter-ai CLI
        res = subprocess.run(
            [sys.executable, str(ROOT / "specter-ai" / "cli.py"), "status"],
            capture_output=True,
            text=True,
            env=os.environ.copy(),
        )
        assert res.returncode == 0 and "Specter AI Status" in res.stdout, res.stderr

        # 3. Verify specter-bridge CLI
        res = subprocess.run(
            [sys.executable, str(ROOT / "specter-bridge" / "specter_app.py"), "status"],
            capture_output=True,
            text=True,
        )
        assert res.returncode == 0 and "Specter App Runtime Status" in res.stdout, res.stderr

        # 4. Verify all critical ISO build & OS overlay files exist
        required_files = [
            ROOT / "VERSION",
            ROOT / "os" / "build.sh",
            ROOT / "os" / "config" / "package-lists" / "specter.list.chroot",
            ROOT / "os" / "config" / "hooks" / "live" / "0120-configure-specter.hook.chroot",
            ROOT / "os" / "config" / "includes.chroot" / "etc" / "systemd" / "user" / "specter-ai-gateway.service",
            ROOT / "os" / "config" / "includes.chroot" / "usr" / "share" / "wayland-sessions" / "specter.desktop",
            ROOT / "os" / "config" / "includes.chroot" / "usr" / "local" / "bin" / "specter-lock",
            ROOT / "os" / "config" / "includes.chroot" / "etc" / "skel" / ".config" / "labwc" / "rc.xml",
            ROOT / "os" / "config" / "includes.chroot" / "usr" / "share" / "applications" / "specter-files.desktop",
            ROOT / "specter-ui" / "native" / "shell.py",
            ROOT / "specter-ui" / "native" / "launcher.py",
            ROOT / "specter-ui" / "native" / "files.py",
            ROOT / "specter-ui" / "native" / "settings.py",
            ROOT / "os" / "config" / "includes.chroot" / "usr" / "share" / "backgrounds" / "specter-liquid-glass.svg",
            ROOT / "os" / "config" / "includes.chroot" / "usr" / "local" / "bin" / "specter-diagnostics",
            ROOT / "Dockerfile.builder",
            ROOT / "scripts" / "build-windows.ps1",
            ROOT / "scripts" / "check-debian-packages.py",
            ROOT / ".github" / "workflows" / "build-iso.yml",
            ROOT / ".github" / "workflows" / "build-mobile.yml",
        ]
        for f in required_files:
            assert f.exists(), f"Missing required OS file: {f}"
        assert not (ROOT / "os" / "config" / "hooks" / "live" / "0100-install-waydroid.hook.chroot").exists()
        assert not (ROOT / "os" / "config" / "hooks" / "live" / "0110-install-ollama.hook.chroot").exists()
        assert "specter-session-init" not in (ROOT / "os" / "config" / "hooks" / "live" / "0120-configure-specter.hook.chroot").read_text(encoding="utf-8")

        # 5. Exercise stored wallpaper preferences and supported session controls.
        wallpaper_dir = Path(tmp) / "wallpapers"
        wallpaper_dir.mkdir()
        wallpaper_file = wallpaper_dir / "spectre-mountain-gold.jpg"
        wallpaper_file.write_bytes(b"test image placeholder")
        with (
            patch.object(system_ops.platform, "system", return_value="Linux"),
            patch.object(system_ops.shutil, "which", return_value="/usr/bin/specter-lock"),
            patch.object(system_ops, "WALLPAPER_DIR", wallpaper_dir),
            patch.object(system_ops.subprocess, "Popen") as popen,
            patch.object(system_ops.Path, "home", return_value=Path(tmp)),
        ):
            wallpaper_result = system_ops.set_wallpaper(str(wallpaper_file))
            assert wallpaper_result["ok"] and wallpaper_result["applied"] is True
            lock_result = system_ops.power_action("lock")
            assert lock_result["ok"]
            assert popen.call_args.args[0] == ["/usr/bin/specter-lock"]
            trackpad_result = system_ops.toggle_trackpad(tap_to_click=True)
            assert not trackpad_result["ok"] and "not connected" in trackpad_result["error"]

    print("ALL SPECTER OS VERIFICATION CHECKS PASSED!")


if __name__ == "__main__":
    main()
