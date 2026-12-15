#!/usr/bin/env python3
"""Native Specter Settings with working links to Linux device controls."""

from __future__ import annotations

import json
import shutil
import subprocess
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, GLib, Gtk  # noqa: E402


PREFS = Path.home() / ".config" / "specter-ai" / "desktop.json"
WALLPAPER_DIR = Path("/usr/share/backgrounds/spectre")
WALLPAPERS = {
    "Golden Mountain": "spectre-mountain-gold.jpg",
    "Obsidian Waves": "spectre-gold-waves.jpg",
}


def style() -> None:
    css = b"""
    window, .background { background: #101114; color: #f4f0e8; }
    label { color: #f4f0e8; }
    headerbar { background: #090a0c; border-bottom: 1px solid #966619; }
    button { background: #191a1e; color: #f4f0e8; border: 1px solid #574322; border-radius: 10px; padding: 8px 12px; }
    button:hover { background: #49320e; border-color: #f0b532; }
    .sidebar { background: #17181b; border-right: 1px solid #40382c; }
    .gold { color: #f2bc3d; font-weight: 700; }
    .muted { color: #bdb8ae; }
    .section-title { font-size: 22px; font-weight: 700; }
    .card { background: #17181c; border: 1px solid #574322; border-radius: 14px; padding: 16px; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)


class SpecterSettings(Gtk.Application):
    def __init__(self) -> None:
        super().__init__(application_id="org.specter.os.settings")
        self.content: Gtk.Box | None = None
        self.status: Gtk.Label | None = None
        self.page_title: Gtk.Label | None = None

    def do_activate(self) -> None:
        style()
        window = Gtk.ApplicationWindow(application=self)
        window.set_title("Specter Settings")
        window.set_default_size(1100, 720)
        window.set_icon_name("preferences-system")
        header = Gtk.HeaderBar()
        header.set_show_close_button(True)
        header.props.title = "Specter OS"
        header.props.subtitle = "Settings"
        window.set_titlebar(header)
        search = Gtk.SearchEntry()
        search.set_placeholder_text("Search settings")
        search.set_width_chars(26)
        header.pack_end(search)

        layout = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL)
        window.add(layout)
        nav = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        nav.set_size_request(220, -1)
        nav.set_border_width(12)
        nav.get_style_context().add_class("sidebar")
        sections = [
            ("Home", self.show_home),
            ("System", self.show_system),
            ("Personalization", self.show_personalization),
            ("Network & Internet", self.show_network),
            ("Devices", self.show_devices),
            ("Accounts", self.show_accounts),
            ("Apps", self.show_apps),
            ("Updates", self.show_updates),
        ]
        for name, callback in sections:
            button = Gtk.Button(label=name)
            button.set_relief(Gtk.ReliefStyle.NONE)
            button.set_halign(Gtk.Align.FILL)
            button.connect("clicked", lambda _button, cb=callback: cb())
            nav.pack_start(button, False, False, 0)
        layout.pack_start(nav, False, False, 0)

        viewport = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=15)
        viewport.set_border_width(25)
        layout.pack_start(viewport, True, True, 0)
        self.page_title = Gtk.Label(label="Settings", xalign=0)
        self.page_title.get_style_context().add_class("section-title")
        viewport.pack_start(self.page_title, False, False, 0)
        self.content = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=14)
        viewport.pack_start(self.content, True, True, 0)
        self.status = Gtk.Label(label="", xalign=0, wrap=True)
        self.status.get_style_context().add_class("muted")
        viewport.pack_end(self.status, False, False, 0)
        self.show_home()
        window.show_all()

    def clear(self, title: str) -> None:
        assert self.content is not None and self.page_title is not None
        self.page_title.set_text(title)
        for child in self.content.get_children():
            self.content.remove(child)
        if self.status:
            self.status.set_text("")
        GLib.idle_add(self.content.show_all)

    def card(self, title: str, detail: str, action: str | None = None, callback=None) -> Gtk.Box:
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=6)
        box.get_style_context().add_class("card")
        box.pack_start(Gtk.Label(label=title, xalign=0), False, False, 0)
        description = Gtk.Label(label=detail, xalign=0, wrap=True)
        description.get_style_context().add_class("muted")
        box.pack_start(description, False, False, 0)
        if action and callback:
            button = Gtk.Button(label=action)
            button.set_halign(Gtk.Align.START)
            button.connect("clicked", lambda *_: callback())
            box.pack_start(button, False, False, 5)
        assert self.content is not None
        self.content.pack_start(box, False, False, 0)
        return box

    def show_home(self) -> None:
        self.clear("Manage your Specter OS experience")
        self.card("Specter OS", "Limitless by Design  ·  Native desktop session", "System information", self.show_system)
        self.card("Network & Internet", "Manage Wi-Fi, Ethernet, VPN, and network connections.", "Open network settings", lambda: self.open_tool("nm-connection-editor"))
        self.card("Devices", "Connect Bluetooth devices and manage sound output.", "Open Bluetooth", lambda: self.open_tool("blueman-manager"))
        self.card("Personalization", "Choose a Specter wallpaper for your desktop.", "Change wallpaper", self.show_personalization)
        self.card("Accounts", "Manage your local device profile and Specter Account.", "Open account", lambda: self.open_tool("specter-welcome", "--accounts"))

    def show_system(self) -> None:
        self.clear("System")
        version = Path("/etc/specter/version")
        try:
            release = version.read_text(encoding="utf-8").strip()
        except OSError:
            release = "development"
        import platform
        self.card("About this device", f"Specter OS {release}\nDevice: {platform.node()}\nKernel: {platform.release()}\nArchitecture: {platform.machine()}")
        self.card("Display", "Display configuration is managed by the current Wayland compositor. Specter’s display controls are still being built.")
        self.card("Sound", "Adjust output and input levels.", "Open sound controls", lambda: self.open_tool("pavucontrol"))
        self.card("Power", "Lock, restart, and shut down from the Specter panel power menu.")

    def show_personalization(self) -> None:
        self.clear("Personalization")
        self.card("Desktop wallpaper", "Select a bundled Specter background. The desktop updates after you save.")
        selector = Gtk.ComboBoxText()
        for title, filename in WALLPAPERS.items():
            selector.append(filename, title)
        try:
            config = json.loads(PREFS.read_text(encoding="utf-8"))
            active = config.get("wallpaper", "spectre-mountain-gold.jpg")
        except (OSError, json.JSONDecodeError):
            active = "spectre-mountain-gold.jpg"
        selector.set_active_id(active if active in WALLPAPERS.values() else "spectre-mountain-gold.jpg")
        assert self.content is not None
        self.content.pack_start(selector, False, False, 0)
        save = Gtk.Button(label="Apply wallpaper")
        save.set_halign(Gtk.Align.START)
        save.connect("clicked", lambda *_: self.save_wallpaper(selector.get_active_id()))
        self.content.pack_start(save, False, False, 0)
        self.card("Theme", "Specter’s current desktop uses the dark and gold color system.")

    def save_wallpaper(self, filename: str | None) -> None:
        if not filename or filename not in WALLPAPERS.values() or not (WALLPAPER_DIR / filename).is_file():
            self.message("That wallpaper is not available in this build.")
            return
        try:
            PREFS.parent.mkdir(parents=True, exist_ok=True)
            try:
                data = json.loads(PREFS.read_text(encoding="utf-8"))
            except (OSError, json.JSONDecodeError):
                data = {}
            data["wallpaper"] = filename
            PREFS.write_text(json.dumps(data, indent=2), encoding="utf-8")
            self.message("Wallpaper saved. The desktop is applying it.")
        except OSError as error:
            self.message(f"Couldn’t save wallpaper: {error}")

    def show_network(self) -> None:
        self.clear("Network & Internet")
        self.card("Wi-Fi and Ethernet", "Choose a wireless network, inspect connections, or edit VPN settings.", "Open network settings", lambda: self.open_tool("nm-connection-editor"))
        self.card("Network status", self.network_status())

    @staticmethod
    def network_status() -> str:
        executable = shutil.which("nmcli")
        if not executable:
            return "Network service is unavailable."
        try:
            result = subprocess.run([executable, "-t", "-f", "STATE,CONNECTIVITY", "general"], capture_output=True, text=True, timeout=3, check=False)
            return result.stdout.strip() or "Network status is unavailable."
        except (OSError, subprocess.TimeoutExpired):
            return "Could not read network status."

    def show_devices(self) -> None:
        self.clear("Devices")
        self.card("Bluetooth", "Pair and manage Bluetooth devices.", "Open Bluetooth settings", lambda: self.open_tool("blueman-manager"))
        self.card("Audio", "Select an output device and adjust volume.", "Open audio controls", lambda: self.open_tool("pavucontrol"))
        self.card("Removable drives", "Specter Files lists mounted removable drives in its Devices section.", "Open Files", lambda: self.open_tool("specter-files"))

    def show_accounts(self) -> None:
        self.clear("Accounts")
        self.card("Specter Account", "Sign in to sync your Specter profile and use connected cloud features. A Specter Account is separate from this device login.", "Manage Specter Account", lambda: self.open_tool("specter-welcome", "--accounts"))
        self.card("Device login", "The live image uses a temporary local device session. An installed version needs first-run local-user setup before it can be used as a personal computer.")

    def show_apps(self) -> None:
        self.clear("Apps")
        self.card("Installed applications", "Open the Specter app launcher and start installed applications.", "Open app launcher", lambda: self.open_tool("specter-launcher"))
        self.card("Specter Store", "A signed Specter application catalogue and installation source have not been configured for this image.")

    def show_updates(self) -> None:
        self.clear("Updates")
        self.card("Specter OS updates", "The signed Specter update repository and rollback client are not available yet. This image does not install updates through GitHub directly.")
        self.card("Package sources", "System package configuration is maintained by the image build. Do not use this live preview for personal data or production work.")

    def open_tool(self, tool: str, *args: str) -> None:
        executable = shutil.which(tool)
        if not executable:
            self.message(f"{tool} is not installed in this image.")
            return
        try:
            subprocess.Popen([executable, *args], start_new_session=True)
        except OSError as error:
            self.message(f"Could not open {tool}: {error}")

    def message(self, text: str) -> None:
        if self.status:
            self.status.set_text(text)


if __name__ == "__main__":
    raise SystemExit(SpecterSettings().run([]))
