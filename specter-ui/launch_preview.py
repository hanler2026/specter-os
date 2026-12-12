#!/usr/bin/env python3
"""Launch Specter Control Center & Specter AI Gateway locally (Windows/Linux/macOS)."""

from __future__ import annotations

import os
import sys
import threading
import time
import webbrowser
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "specter-ai"))

from gateway import run_server  # noqa: E402


def main() -> None:
    port = int(os.environ.get("SPECTER_AI_PORT", "11435"))
    ui_dir = ROOT / "specter-ui" / "web"
    url = f"http://127.0.0.1:{port}"

    def _open_browser() -> None:
        time.sleep(0.8)
        webbrowser.open(url)

    threading.Thread(target=_open_browser, daemon=True).start()
    print(f"Launching Specter Control Center at {url}")
    run_server(host="127.0.0.1", port=port, ui_dir=ui_dir)


if __name__ == "__main__":
    main()
