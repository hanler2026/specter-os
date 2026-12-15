#!/usr/bin/env python3
"""Specter desktop session shell for the Labwc Wayland compositor."""

from __future__ import annotations

import json
import shutil
import subprocess
import sys
from datetime import datetime
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
gi.require_version("GtkLayerShell", "0.1")
gi.require_version("GdkPixbuf", "2.0")
from gi.repository import Gdk, GdkPixbuf, GLib, Gtk, GtkLayerShell  # noqa: E402


ROOT = Path("/usr/share")
ASSET_DIR = ROOT / "backgrounds" / "spectre"
EMBLEM = ROOT / "pixmaps" / "spectre" / "spectre-emblem.png"
PREFS = Path.home() / ".config" / "specter-ai" / "desktop.json"
DEFAULT_WALLPAPER = "spectre-mountain-gold.jpg"
WALLPAPERS = {"spectre-mountain-gold.jpg", "spectre-gold-waves.jpg"}


def load_wallpaper_name() -> str:
    try:
        value = json.loads(PREFS.read_text(encoding="utf-8")).get("wallpaper", DEFAULT_WALLPAPER)
    except (OSError, json.JSONDecodeError, AttributeError):
        value = DEFAULT_WALLPAPER
    return value if value in WALLPAPERS else DEFAULT_WALLPAPER


def desktop_css() -> None:
    css = b"""
    * { font-family: Inter, sans-serif; }
    window { background: transparent; color: #fff; }
    .panel { background: rgba(9, 10, 13, 0.94); border: 1px solid rgba(226, 173, 59, 0.72); border-radius: 18px; }
    .rail { background: rgba(8, 9, 13, 0.91); border: 1px solid rgba(226, 173, 59, 0.72); border-radius: 24px; }
    .card { background: rgba(11, 12, 16, 0.93); border: 1px solid rgba(223, 170, 54, 0.78); border-radius: 20px; }
    .dock { background: rgba(16, 17, 22, 0.95); border: 1px solid rgba(233, 199, 124, 0.9); border-radius: 26px; }
    button { background: rgba(24, 25, 29, 0.86); color: #f8f4eb; border: 1px solid rgba(231, 187, 96, 0.45); border-radius: 12px; padding: 7px 12px; }
    button:hover { background: rgba(156, 101, 11, 0.94); border-color: #ffc83f; }
    .nav { background: transparent; border-color: transparent; padding: 7px 11px; }
    .dock-button { background: transparent; border-color: transparent; padding: 10px; }
    .gold { color: #ffc43d; font-weight: 700; }
    .muted { color: #c5c0b5; font-size: 11px; }
    .large { font-size: 18px; font-weight: 700; }
    .clock { font-weight: 600; }
    progressbar trough { background: rgba(255, 255, 255, 0.18); border-radius: 5px; min-height: 6px; }
    progressbar progress { background: #e9a91d; border-radius: 5px; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(
        Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION
    )


def layer_window(name: str, layer: GtkLayerShell.Layer) -> Gtk.Window:
    window = Gtk.Window(type=Gtk.WindowType.TOPLEVEL)
    window.set_title(name)
    window.set_decorated(False)
    window.set_resizable(False)
    window.set_accept_focus(False)
    window.set_focus_on_map(False)
    screen = window.get_screen()
    visual = screen.get_rgba_visual() if screen else None
    if visual:
        window.set_visual(visual)
    window.set_app_paintable(True)
    GtkLayerShell.init_for_window(window)
    GtkLayerShell.set_namespace(window, name)
    GtkLayerShell.set_layer(window, layer)
    GtkLayerShell.set_keyboard_mode(window, GtkLayerShell.KeyboardMode.NONE)
    return window


def run(command: list[str]) -> None:
    try:
        subprocess.Popen(command, start_new_session=True)
    except (OSError, FileNotFoundError) as error:
        print(f"Specter: could not start {command[0]}: {error}", file=sys.stderr)


def launch(command: str, *args: str) -> None:
    executable = shutil.which(command)
    if executable:
        run([executable, *args])
    else:
        print(f"Specter: {command} is not installed in this image", file=sys.stderr)


def label(text: str, style: str | None = None, xalign: float = 0.5) -> Gtk.Label:
    widget = Gtk.Label(label=text, xalign=xalign)
    if style:
        widget.get_style_context().add_class(style)
    return widget


class SpecterShell:
    def __init__(self) -> None:
        if not GtkLayerShell.is_supported():
            raise RuntimeError("Specter Shell needs a Wayland compositor with the layer-shell protocol")
        self.display = Gdk.Display.get_default()
        self.monitor = self.display.get_primary_monitor() if self.display else None
        geometry = self.monitor.get_geometry() if self.monitor else None
        self.width, self.height = (geometry.width, geometry.height) if geometry else (1440, 900)
        self.cpu_previous = self._cpu_ticks()
        self.wallpaper_name = ""
        self.wallpaper = layer_window("specter-wallpaper", GtkLayerShell.Layer.BACKGROUND)
        GtkLayerShell.set_anchor(self.wallpaper, GtkLayerShell.Edge.TOP, True)
        GtkLayerShell.set_anchor(self.wallpaper, GtkLayerShell.Edge.RIGHT, True)
        GtkLayerShell.set_anchor(self.wallpaper, GtkLayerShell.Edge.BOTTOM, True)
        GtkLayerShell.set_anchor(self.wallpaper, GtkLayerShell.Edge.LEFT, True)
        GtkLayerShell.set_exclusive_zone(self.wallpaper, 0)
        self.wallpaper_image = Gtk.Image()
        self.wallpaper.add(self.wallpaper_image)
        self.reload_wallpaper()

        self.panel = self._make_panel()
        self.rail = self._make_rail()
        self.cards = self._make_cards()
        self.dock = self._make_dock()
        GLib.timeout_add_seconds(2, self.refresh_live_data)

    def _make_panel(self) -> Gtk.Window:
        window = layer_window("specter-panel", GtkLayerShell.Layer.TOP)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.TOP, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.LEFT, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.RIGHT, True)
        GtkLayerShell.set_exclusive_zone(window, 62)
        row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=8)
        row.get_style_context().add_class("panel")
        row.set_border_width(7)
        emblem = Gtk.Image.new_from_file(str(EMBLEM))
        emblem.set_pixel_size(34)
        row.pack_start(emblem, False, False, 6)
        brand = Gtk.Button(label="Specter OS")
        brand.get_style_context().add_class("nav")
        brand.get_style_context().add_class("gold")
        brand.connect("clicked", lambda *_: launch("specter-launcher"))
        row.pack_start(brand, False, False, 0)
        for title, command in (("Files", "specter-files"), ("Apps", "specter-launcher"), ("Account", "specter-welcome"), ("Settings", "specter-settings")):
            item = Gtk.Button(label=title)
            item.get_style_context().add_class("nav")
            item.connect("clicked", lambda _button, cmd=command: launch(cmd, "--accounts") if cmd == "specter-welcome" else launch(cmd))
            row.pack_start(item, False, False, 0)
        self.search = Gtk.Entry()
        self.search.set_placeholder_text("Search apps and files  ·  Super + Space")
        self.search.set_width_chars(27)
        self.search.connect("activate", self.search_entered)
        row.pack_start(self.search, True, True, 15)
        self.network_status = label("◉  Network", "muted")
        row.pack_end(self.network_status, False, False, 10)
        self.clock = label("", "clock")
        row.pack_end(self.clock, False, False, 12)
        power = Gtk.Button(label="⏻")
        power.set_tooltip_text("Power and session actions")
        power.get_style_context().add_class("nav")
        power.connect("clicked", self.show_power_menu)
        row.pack_end(power, False, False, 0)
        window.add(row)
        window.show_all()
        return window

    def _make_rail(self) -> Gtk.Window:
        window = layer_window("specter-app-rail", GtkLayerShell.Layer.BOTTOM)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.LEFT, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.TOP, True)
        GtkLayerShell.set_margin(window, GtkLayerShell.Edge.LEFT, 16)
        GtkLayerShell.set_margin(window, GtkLayerShell.Edge.TOP, 84)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=9)
        box.get_style_context().add_class("rail")
        box.set_border_width(9)
        shortcuts = [
            ("⌂", "Home", "specter-files"),
            ("▦", "Applications", "specter-launcher"),
            ("▤", "Files", "specter-files"),
            ("⚙", "Settings", "specter-settings"),
            ("✉", "Account", "specter-welcome"),
            ("◎", "Browser", "chromium"),
        ]
        for icon, title, command in shortcuts:
            button = Gtk.Button(label=f"{icon}\n{title}")
            button.set_tooltip_text(title)
            button.set_size_request(80, 60)
            button.connect("clicked", lambda _button, cmd=command: launch(cmd, "--accounts") if cmd == "specter-welcome" else launch(cmd))
            box.pack_start(button, False, False, 0)
        window.add(box)
        window.show_all()
        return window

    def _make_cards(self) -> Gtk.Window:
        window = layer_window("specter-system-cards", GtkLayerShell.Layer.BOTTOM)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.RIGHT, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.TOP, True)
        GtkLayerShell.set_margin(window, GtkLayerShell.Edge.RIGHT, 20)
        GtkLayerShell.set_margin(window, GtkLayerShell.Edge.TOP, 84)
        box = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=10)
        box.set_size_request(285, -1)
        ai = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=7)
        ai.get_style_context().add_class("card")
        ai.set_border_width(14)
        ai.pack_start(label("✦  Specter AI", "large"), False, False, 0)
        ai.pack_start(label("Your workspace assistant", "muted"), False, False, 0)
        ai_button = Gtk.Button(label="Open AI workspace")
        ai_button.connect("clicked", lambda *_: launch("chromium", "--app=http://127.0.0.1:11435/?tab=ai&standalone=1"))
        ai.pack_start(ai_button, False, False, 4)
        box.pack_start(ai, False, False, 0)

        performance = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=8)
        performance.get_style_context().add_class("card")
        performance.set_border_width(14)
        performance.pack_start(label("System performance", "large"), False, False, 0)
        self.cpu_label = label("CPU  —", "muted", 0)
        self.cpu_bar = Gtk.ProgressBar()
        self.mem_label = label("Memory  —", "muted", 0)
        self.mem_bar = Gtk.ProgressBar()
        self.disk_label = label("Storage  —", "muted", 0)
        self.disk_bar = Gtk.ProgressBar()
        for child in (self.cpu_label, self.cpu_bar, self.mem_label, self.mem_bar, self.disk_label, self.disk_bar):
            performance.pack_start(child, False, False, 0)
        box.pack_start(performance, False, False, 0)

        actions = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=7)
        actions.get_style_context().add_class("card")
        actions.set_border_width(14)
        actions.pack_start(label("Quick actions", "large"), False, False, 0)
        for title, command in (("Wi-Fi and networks", "nm-connection-editor"), ("Bluetooth devices", "blueman-manager"), ("Sound", "pavucontrol")):
            button = Gtk.Button(label=title)
            button.connect("clicked", lambda _button, cmd=command: launch(cmd))
            actions.pack_start(button, False, False, 0)
        box.pack_start(actions, False, False, 0)
        window.add(box)
        window.show_all()
        self.refresh_live_data()
        return window

    def _make_dock(self) -> Gtk.Window:
        window = layer_window("specter-dock", GtkLayerShell.Layer.TOP)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.BOTTOM, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.LEFT, True)
        GtkLayerShell.set_anchor(window, GtkLayerShell.Edge.RIGHT, True)
        GtkLayerShell.set_exclusive_zone(window, 74)
        GtkLayerShell.set_margin(window, GtkLayerShell.Edge.BOTTOM, 12)
        row = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=5)
        row.set_halign(Gtk.Align.CENTER)
        row.get_style_context().add_class("dock")
        row.set_border_width(6)
        pins = [
            ("⌂", "Files", "specter-files"),
            ("◎", "Browser", "chromium"),
            ("▦", "Apps", "specter-launcher"),
            ("✦", "Specter AI", "specter-ai"),
            ("▣", "Terminal", "foot"),
            ("⚙", "Settings", "specter-settings"),
            ("✉", "Account", "specter-welcome"),
        ]
        for icon, title, command in pins:
            button = Gtk.Button(label=f"{icon}\n{title}")
            button.get_style_context().add_class("dock-button")
            button.set_tooltip_text(title)
            button.connect("clicked", lambda _button, cmd=command: launch(cmd, "--accounts") if cmd == "specter-welcome" else launch(cmd))
            row.pack_start(button, False, False, 0)
        window.add(row)
        window.show_all()
        return window

    def reload_wallpaper(self) -> None:
        name = load_wallpaper_name()
        if name == self.wallpaper_name:
            return
        image_path = ASSET_DIR / name
        try:
            pixbuf = GdkPixbuf.Pixbuf.new_from_file_at_scale(str(image_path), self.width, self.height, False)
            self.wallpaper_image.set_from_pixbuf(pixbuf)
            self.wallpaper.set_size_request(self.width, self.height)
            self.wallpaper_name = name
            if not self.wallpaper.get_visible():
                self.wallpaper.show_all()
        except (OSError, GLib.Error) as error:
            print(f"Specter: wallpaper unavailable ({error})", file=sys.stderr)

    def refresh_live_data(self) -> bool:
        self.clock.set_text(datetime.now().astimezone().strftime("%a, %b %d  %H:%M"))
        self.network_status.set_text(self.network_name())
        cpu = self._cpu_usage()
        memory = self._memory_usage()
        try:
            disk = shutil.disk_usage(Path.home())
            disk_used = 1.0 - disk.free / max(disk.total, 1)
            disk_text = f"Storage  {disk.free // (1024**3)} GB free of {disk.total // (1024**3)} GB"
        except OSError:
            disk_used, disk_text = 0.0, "Storage unavailable"
        self.cpu_label.set_text(f"CPU  {cpu:.0f}%")
        self.cpu_bar.set_fraction(cpu / 100)
        self.mem_label.set_text(f"Memory  {memory:.0f}%")
        self.mem_bar.set_fraction(memory / 100)
        self.disk_label.set_text(disk_text)
        self.disk_bar.set_fraction(disk_used)
        self.reload_wallpaper()
        return True

    def network_name(self) -> str:
        executable = shutil.which("nmcli")
        if not executable:
            return "◉  Network settings"
        try:
            result = subprocess.run(
                [executable, "-t", "-f", "ACTIVE,SSID", "device", "wifi"],
                capture_output=True,
                text=True,
                timeout=2,
                check=False,
            )
            for line in result.stdout.splitlines():
                if line.startswith("yes:"):
                    ssid = line.partition(":")[2].strip() or "Connected"
                    return f"◉  {ssid[:18]}"
        except (OSError, subprocess.TimeoutExpired):
            pass
        return "◉  Network settings"

    def _cpu_ticks(self) -> tuple[int, int]:
        try:
            values = [int(value) for value in Path("/proc/stat").read_text().splitlines()[0].split()[1:]]
            idle = values[3] + (values[4] if len(values) > 4 else 0)
            return sum(values), idle
        except (OSError, ValueError, IndexError):
            return 0, 0

    def _cpu_usage(self) -> float:
        current = self._cpu_ticks()
        total_delta, idle_delta = current[0] - self.cpu_previous[0], current[1] - self.cpu_previous[1]
        self.cpu_previous = current
        return max(0.0, min(100.0, 100.0 * (1 - idle_delta / total_delta))) if total_delta > 0 else 0.0

    @staticmethod
    def _memory_usage() -> float:
        try:
            values = {}
            for line in Path("/proc/meminfo").read_text().splitlines():
                key, _, value = line.partition(":")
                values[key] = int(value.strip().split()[0])
            total, available = values["MemTotal"], values["MemAvailable"]
            return max(0, min(100, 100 * (total - available) / total))
        except (OSError, ValueError, KeyError, IndexError):
            return 0.0

    def search_entered(self, entry: Gtk.Entry) -> None:
        query = entry.get_text().strip()
        if query:
            launch("specter-launcher", "--search", query)
        entry.set_text("")

    def show_power_menu(self, button: Gtk.Button) -> None:
        menu = Gtk.Menu()
        for title, action in (("Lock screen", "lock"), ("Log out", "logout"), ("Restart…", "restart"), ("Shut down…", "poweroff")):
            item = Gtk.MenuItem(label=title)
            item.connect("activate", self.power_action, action)
            menu.append(item)
        menu.show_all()
        menu.popup_at_widget(button, Gdk.Gravity.SOUTH_EAST, Gdk.Gravity.NORTH_EAST, None)

    def power_action(self, _item: Gtk.MenuItem, action: str) -> None:
        if action == "lock":
            launch("specter-lock")
            return
        if action == "logout":
            run(["labwc", "-e"])
            return
        dialog = Gtk.MessageDialog(
            transient_for=self.panel,
            flags=Gtk.DialogFlags.MODAL,
            message_type=Gtk.MessageType.WARNING,
            buttons=Gtk.ButtonsType.CANCEL,
            text="Restart Specter OS?" if action == "restart" else "Shut down Specter OS?",
        )
        dialog.add_button("Restart" if action == "restart" else "Shut down", Gtk.ResponseType.ACCEPT)
        response = dialog.run()
        dialog.destroy()
        if response == Gtk.ResponseType.ACCEPT:
            run(["systemctl", "reboot" if action == "restart" else "poweroff"])


if __name__ == "__main__":
    Gtk.init(sys.argv)
    desktop_css()
    try:
        SpecterShell()
        Gtk.main()
    except Exception as error:
        print(f"Specter Shell could not start: {error}", file=sys.stderr)
        raise SystemExit(1)
