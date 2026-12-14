#!/usr/bin/env python3
"""Native Specter app hub for the KDE Plasma desktop."""

from __future__ import annotations

import json
import shutil
import subprocess
import urllib.error
import urllib.request

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gtk  # noqa: E402


API = "http://127.0.0.1:11435"


def request(path: str) -> tuple[int, dict]:
    req = urllib.request.Request(API + path, headers={"Accept": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=5) as response:
            raw = response.read().decode("utf-8", errors="replace")
            return response.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        return error.code, {"error": str(error)}
    except Exception as error:
        return 0, {"error": str(error)}


def add_style() -> None:
    css = b"""
    window, .background { background: #0b0d12; color: #eee9df; }
    label { color: #eee9df; }
    .title { font-size: 27px; font-weight: 700; color: #f1c15b; }
    .subtitle { color: #aaa69d; font-size: 12px; }
    .card { background: #151922; border: 1px solid #343a45; border-radius: 13px; }
    button { background: #171c25; color: #f5f0e6; border: 1px solid #4b463a; border-radius: 11px; padding: 14px; }
    button:hover { background: #242a34; border-color: #dba83e; }
    .app-name { font-weight: 700; font-size: 13px; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)


class SpecterHub(Gtk.Application):
    def __init__(self) -> None:
        super().__init__(application_id="org.specter.os.hub")
        self.window: Gtk.ApplicationWindow | None = None
        self.status_label: Gtk.Label | None = None
        self.user_label: Gtk.Label | None = None

    def do_activate(self) -> None:
        add_style()
        self.window = Gtk.ApplicationWindow(application=self)
        self.window.set_title("Specter OS")
        self.window.set_default_size(1040, 720)
        self.window.set_position(Gtk.WindowPosition.CENTER)
        self.window.set_icon_from_file("/usr/share/pixmaps/spectre/spectre-emblem.png")

        root = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=22)
        root.set_border_width(32)
        self.window.add(root)

        header = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=18)
        logo = Gtk.Image.new_from_file("/usr/share/pixmaps/spectre/spectre-emblem.png")
        logo.set_pixel_size(70)
        header.pack_start(logo, False, False, 0)
        titles = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=5)
        heading = Gtk.Label(label="SPECTER OS", xalign=0)
        heading.get_style_context().add_class("title")
        self.user_label = Gtk.Label(label="Your native desktop", xalign=0)
        self.user_label.get_style_context().add_class("subtitle")
        titles.pack_start(heading, False, False, 0)
        titles.pack_start(self.user_label, False, False, 0)
        header.pack_start(titles, True, True, 0)
        account = Gtk.Button(label="Specter ID")
        account.connect("clicked", lambda *_: self.launch(["specter-welcome", "--accounts"]))
        header.pack_end(account, False, False, 0)
        root.pack_start(header, False, False, 0)

        section = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        section_label = Gtk.Label(label="Your workspace", xalign=0)
        section_label.get_style_context().add_class("subtitle")
        section.pack_start(section_label, False, False, 0)
        grid = Gtk.Grid(column_spacing=14, row_spacing=14)
        section.pack_start(grid, False, False, 0)
        apps = [
            ("CRM preview", "Open the browser-based CRM prototype", ["crm-preview"]),
            ("Files", "Browse files and removable drives", ["dolphin"]),
            ("Internet", "Open the Specter web browser", ["chromium"]),
            ("Terminal", "Run Linux commands", ["konsole"]),
            ("Software", "Install and update Linux applications", ["plasma-discover"]),
            ("System Settings", "Set up displays, sound, Wi-Fi, and devices", ["systemsettings"]),
            ("Bluetooth", "Pair Bluetooth devices", ["blueman-manager"]),
            ("Diagnostics", "Review network, audio, gateway, and boot state", ["konsole", "-e", "specter-diagnostics"]),
            ("Specter Store preview", "Open the browser Store prototype", ["specter-control-center", "store"]),
        ]
        for index, (name, description, command) in enumerate(apps):
            button = Gtk.Button()
            box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=7)
            label = Gtk.Label(label=name)
            label.get_style_context().add_class("app-name")
            detail = Gtk.Label(label=description, wrap=True, justify=Gtk.Justification.CENTER)
            detail.get_style_context().add_class("subtitle")
            box.pack_start(label, False, False, 0)
            box.pack_start(detail, False, False, 0)
            button.add(box)
            button.set_size_request(200, 102)
            button.connect("clicked", self.open_app, command)
            grid.attach(button, index % 4, index // 4, 1, 1)

        root.pack_start(section, False, False, 0)
        footer = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
        self.status_label = Gtk.Label(label="", xalign=0, wrap=True)
        self.status_label.get_style_context().add_class("subtitle")
        refresh = Gtk.Button(label="Refresh status")
        refresh.connect("clicked", lambda *_: self.refresh_status())
        footer.pack_start(self.status_label, True, True, 0)
        footer.pack_end(refresh, False, False, 0)
        root.pack_end(footer, False, False, 0)

        self.refresh_status()
        self.window.show_all()

    def open_app(self, _button: Gtk.Button, command: list[str]) -> None:
        if command == ["specter-control-center", "store"]:
            command = ["chromium", "--app=http://127.0.0.1:11435/?tab=store&standalone=1"]
        elif command == ["crm-preview"]:
            command = ["chromium", "--app=http://127.0.0.1:11435/crm.html"]
        self.launch(command)

    def launch(self, command: list[str]) -> None:
        executable = shutil.which(command[0])
        if not executable:
            if self.status_label:
                self.status_label.set_text(f"{command[0]} is not installed in this build.")
            return
        try:
            subprocess.Popen([executable, *command[1:]], start_new_session=True)
        except OSError as error:
            if self.status_label:
                self.status_label.set_text(f"Could not open {command[0]}: {error}")

    def refresh_status(self) -> None:
        status, result = request("/api/status")
        if status >= 300:
            if self.status_label:
                self.status_label.set_text("Specter local services are not responding. Open Diagnostics to inspect status, or restart the session.")
            return
        profile = result.get("profile", {})
        version = result.get("version", "")
        if self.user_label:
            self.user_label.set_text(f"{profile.get('display_name') or 'Your workspace'}  ·  Specter OS {version}")
        session_status, session = request("/api/account/session")
        if self.status_label:
            if session_status < 300 and session.get("authenticated"):
                self.status_label.set_text(f"Specter ID connected: {session.get('user', {}).get('email', '')}  ·  Plasma Wayland desktop")
            else:
                self.status_label.set_text("Offline profile  ·  Native Plasma desktop")


if __name__ == "__main__":
    raise SystemExit(SpecterHub().run([]))
