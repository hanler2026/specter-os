#!/usr/bin/env python3
"""Specter Files: a native GTK file browser for the Specter desktop."""

from __future__ import annotations

import os
import argparse
from pathlib import Path

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gio, GLib, Gtk  # noqa: E402


HOME = Path.home()
PLACES = [
    ("Home", HOME),
    ("Desktop", HOME / "Desktop"),
    ("Documents", HOME / "Documents"),
    ("Downloads", HOME / "Downloads"),
    ("Pictures", HOME / "Pictures"),
    ("Music", HOME / "Music"),
    ("Videos", HOME / "Videos"),
]


def add_style() -> None:
    css = b"""
    window, .background { background: #111216; color: #f5f1e8; }
    label { color: #f5f1e8; }
    headerbar { background: #0b0c0f; border-bottom: 1px solid #9d6c18; }
    button { background: #1b1c20; color: #f5f1e8; border: 1px solid #4a4232; border-radius: 9px; padding: 7px 12px; }
    button:hover { background: #4e3510; border-color: #efb42d; }
    entry { background: #191a1e; color: #fff; border: 1px solid #6d551e; border-radius: 10px; padding: 8px; }
    .sidebar { background: #17181c; border-right: 1px solid #39332a; }
    .gold { color: #f6c252; font-weight: 700; }
    .muted { color: #b7b2a9; }
    row { border-radius: 7px; }
    row:selected { background: #533a12; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)


class SpecterFiles(Gtk.Application):
    def __init__(self, start_path: str | None = None) -> None:
        super().__init__(application_id="org.specter.os.files", flags=Gio.ApplicationFlags.NON_UNIQUE)
        self.path = Path(start_path).expanduser().resolve() if start_path else HOME
        if not self.path.is_dir():
            self.path = HOME
        self.back_stack: list[Path] = []
        self.forward_stack: list[Path] = []
        self.rows: dict[Gtk.ListBoxRow, Path] = {}
        self.status: Gtk.Label | None = None
        self.path_entry: Gtk.Entry | None = None
        self.listbox: Gtk.ListBox | None = None

    def do_activate(self) -> None:
        add_style()
        window = Gtk.ApplicationWindow(application=self)
        window.set_title("Specter Files")
        window.set_default_size(1120, 740)
        window.set_icon_name("folder")
        self.window = window

        outer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL)
        window.add(outer)
        header = Gtk.HeaderBar()
        header.set_show_close_button(True)
        header.props.title = "Specter Files"
        header.props.subtitle = "Your files and drives"
        window.set_titlebar(header)
        self._header_button(header, "‹", "Back", self.go_back)
        self._header_button(header, "›", "Forward", self.go_forward)
        self._header_button(header, "↑", "Parent folder", self.go_parent)
        self._header_button(header, "⟳", "Refresh", lambda *_: self.populate())
        new_folder = Gtk.Button(label="＋ New folder")
        new_folder.connect("clicked", self.create_folder)
        header.pack_end(new_folder)

        self.path_entry = Gtk.Entry()
        self.path_entry.set_placeholder_text("Enter a folder path")
        self.path_entry.connect("activate", self.navigate_entry)
        outer.pack_start(self.path_entry, False, False, 8)

        body = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=0)
        outer.pack_start(body, True, True, 0)
        sidebar = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
        sidebar.set_size_request(205, -1)
        sidebar.set_border_width(12)
        sidebar.get_style_context().add_class("sidebar")
        for title, path in PLACES:
            if path.exists():
                self._place_button(sidebar, title, path)
        divider = Gtk.Separator(orientation=Gtk.Orientation.HORIZONTAL)
        sidebar.pack_start(divider, False, False, 9)
        sidebar.pack_start(Gtk.Label(label="Devices", xalign=0), False, False, 5)
        self._mount_places(sidebar)
        body.pack_start(sidebar, False, False, 0)

        self.listbox = Gtk.ListBox()
        self.listbox.set_selection_mode(Gtk.SelectionMode.SINGLE)
        self.listbox.connect("row-activated", self.open_row)
        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        scroller.add(self.listbox)
        body.pack_start(scroller, True, True, 0)
        self.status = Gtk.Label(label="", xalign=0)
        self.status.get_style_context().add_class("muted")
        outer.pack_start(self.status, False, False, 10)
        self.populate()
        window.show_all()

    @staticmethod
    def _header_button(header: Gtk.HeaderBar, glyph: str, tooltip: str, callback) -> None:
        button = Gtk.Button(label=glyph)
        button.set_tooltip_text(tooltip)
        button.connect("clicked", callback)
        header.pack_start(button)

    def _place_button(self, sidebar: Gtk.Box, title: str, path: Path) -> None:
        button = Gtk.Button(label=f"  {title}")
        button.set_relief(Gtk.ReliefStyle.NONE)
        button.set_halign(Gtk.Align.FILL)
        button.connect("clicked", lambda *_: self.navigate(path))
        sidebar.pack_start(button, False, False, 0)

    def _mount_places(self, sidebar: Gtk.Box) -> None:
        monitor = Gio.VolumeMonitor.get()
        seen: set[str] = set()
        for mount in monitor.get_mounts():
            root = mount.get_root()
            path = root.get_path()
            name = mount.get_name()
            if path and path not in seen:
                seen.add(path)
                self._place_button(sidebar, name, Path(path))
        if not seen:
            self._place_button(sidebar, "Computer", Path("/"))

    def populate(self) -> None:
        if not self.listbox or not self.path_entry:
            return
        self.path_entry.set_text(str(self.path))
        self.rows.clear()
        for row in self.listbox.get_children():
            self.listbox.remove(row)
        try:
            entries = list(os.scandir(self.path))
            entries = [entry for entry in entries if not entry.name.startswith(".")]
            entries.sort(key=lambda item: (not item.is_dir(follow_symlinks=False), item.name.casefold()))
        except OSError as error:
            if self.status:
                self.status.set_text(f"Can’t open this folder: {error.strerror or error}")
            self.listbox.show_all()
            return
        for entry in entries:
            path = Path(entry.path)
            row = Gtk.ListBoxRow()
            self.rows[row] = path
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=13)
            line.set_border_width(8)
            is_dir = entry.is_dir(follow_symlinks=False)
            icon_name = "folder" if is_dir else self._icon_for(entry.name)
            image = Gtk.Image.new_from_icon_name(icon_name, Gtk.IconSize.DIALOG)
            line.pack_start(image, False, False, 0)
            details = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
            details.pack_start(Gtk.Label(label=entry.name, xalign=0), False, False, 0)
            try:
                info = entry.stat(follow_symlinks=False)
                size = "Folder" if is_dir else self._format_size(info.st_size)
            except OSError:
                size = "Unavailable"
            detail = Gtk.Label(label=size, xalign=0)
            detail.get_style_context().add_class("muted")
            details.pack_start(detail, False, False, 0)
            line.pack_start(details, True, True, 0)
            row.add(line)
            self.listbox.add(row)
        if self.status:
            self.status.set_text(f"{len(entries)} items  ·  {self.path}")
        self.listbox.show_all()

    @staticmethod
    def _icon_for(name: str) -> str:
        suffix = Path(name).suffix.casefold()
        if suffix in {".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg"}:
            return "image-x-generic"
        if suffix in {".mp3", ".wav", ".flac", ".ogg", ".m4a"}:
            return "audio-x-generic"
        if suffix in {".mp4", ".mkv", ".mov", ".avi", ".webm"}:
            return "video-x-generic"
        if suffix in {".pdf", ".doc", ".docx", ".odt", ".txt", ".md"}:
            return "x-office-document"
        if suffix in {".zip", ".tar", ".gz", ".7z", ".rar"}:
            return "package-x-generic"
        if suffix in {".deb", ".appimage"}:
            return "application-x-executable"
        return "text-x-generic"

    @staticmethod
    def _format_size(size: int) -> str:
        units = ("B", "KB", "MB", "GB", "TB")
        value = float(size)
        for unit in units:
            if value < 1024 or unit == units[-1]:
                return f"{value:.0f} {unit}" if unit == "B" else f"{value:.1f} {unit}"
            value /= 1024
        return f"{size} B"

    def navigate(self, path: Path) -> None:
        target = path.expanduser()
        if not target.is_dir():
            return
        target = target.resolve()
        if target != self.path:
            self.back_stack.append(self.path)
            self.forward_stack.clear()
        self.path = target
        self.populate()

    def navigate_entry(self, entry: Gtk.Entry) -> None:
        path = Path(entry.get_text()).expanduser()
        self.navigate(path)

    def go_back(self, *_args) -> None:
        if self.back_stack:
            self.forward_stack.append(self.path)
            self.path = self.back_stack.pop()
            self.populate()

    def go_forward(self, *_args) -> None:
        if self.forward_stack:
            self.back_stack.append(self.path)
            self.path = self.forward_stack.pop()
            self.populate()

    def go_parent(self, *_args) -> None:
        if self.path.parent != self.path:
            self.navigate(self.path.parent)

    def open_row(self, _listbox: Gtk.ListBox, row: Gtk.ListBoxRow) -> None:
        path = self.rows.get(row)
        if not path:
            return
        if path.is_dir():
            self.navigate(path)
            return
        try:
            Gio.AppInfo.launch_default_for_uri(path.as_uri(), None)
        except GLib.Error as error:
            if self.status:
                self.status.set_text(f"Couldn’t open {path.name}: {error.message}")

    def create_folder(self, *_args) -> None:
        dialog = Gtk.Dialog(title="Create folder", transient_for=self.window, flags=Gtk.DialogFlags.MODAL)
        dialog.add_button("Cancel", Gtk.ResponseType.CANCEL)
        dialog.add_button("Create", Gtk.ResponseType.ACCEPT)
        entry = Gtk.Entry()
        entry.set_placeholder_text("Folder name")
        dialog.get_content_area().pack_start(entry, True, True, 12)
        dialog.show_all()
        response = dialog.run()
        name = entry.get_text().strip()
        dialog.destroy()
        if response != Gtk.ResponseType.ACCEPT or not name or name in {".", ".."} or "/" in name:
            return
        try:
            (self.path / name).mkdir()
            self.populate()
        except OSError as error:
            if self.status:
                self.status.set_text(f"Couldn’t create folder: {error.strerror or error}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("paths", nargs="*")
    options = parser.parse_args()
    start = options.paths[0] if options.paths else None
    if start and start.startswith("file://"):
        start = Gio.File.new_for_uri(start).get_path()
    raise SystemExit(SpecterFiles(start).run([]))
