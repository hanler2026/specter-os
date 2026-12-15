#!/usr/bin/env python3
"""Native Specter app launcher built from installed desktop applications."""

from __future__ import annotations

import argparse

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gio, GLib, Gtk  # noqa: E402


def style() -> None:
    css = b"""
    window { background: #111216; color: #f5f1e8; }
    label { color: #f5f1e8; }
    entry { background: #1c1d21; color: white; border: 1px solid #9b701b; border-radius: 16px; padding: 12px; }
    button { background: #1a1b20; color: white; border: 1px solid #45403a; border-radius: 12px; padding: 10px; }
    button:hover { background: #4c3510; border-color: #f0b52e; }
    .heading { font-size: 20px; font-weight: 700; color: #f4bd3f; }
    .muted { color: #b8b3a8; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION)


class AppLauncher(Gtk.Application):
    def __init__(self, search: str = "") -> None:
        super().__init__(application_id="org.specter.os.launcher", flags=Gio.ApplicationFlags.NON_UNIQUE)
        self.initial_search = search
        self.entries: list[tuple[str, str, Gio.AppInfo]] = []
        self.row_apps: dict[Gtk.ListBoxRow, Gio.AppInfo] = {}
        self.listbox: Gtk.ListBox | None = None
        self.search: Gtk.SearchEntry | None = None

    def do_activate(self) -> None:
        style()
        window = Gtk.ApplicationWindow(application=self)
        window.set_title("Specter App Launcher")
        window.set_default_size(650, 590)
        window.set_position(Gtk.WindowPosition.CENTER)
        window.set_icon_name("system-search")
        outer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=12)
        outer.set_border_width(20)
        window.add(outer)
        outer.pack_start(Gtk.Label(label="Applications", xalign=0), False, False, 0)
        title = outer.get_children()[0]
        title.get_style_context().add_class("heading")
        self.search = Gtk.SearchEntry()
        self.search.set_placeholder_text("Search installed applications")
        self.search.connect("search-changed", self.filter_apps)
        outer.pack_start(self.search, False, False, 0)
        scroller = Gtk.ScrolledWindow()
        scroller.set_policy(Gtk.PolicyType.NEVER, Gtk.PolicyType.AUTOMATIC)
        self.listbox = Gtk.ListBox()
        self.listbox.set_selection_mode(Gtk.SelectionMode.NONE)
        self.listbox.connect("row-activated", self.activate_row)
        scroller.add(self.listbox)
        outer.pack_start(scroller, True, True, 0)
        outer.pack_start(Gtk.Label(label="Super + Space opens this launcher", xalign=0), False, False, 0)
        outer.get_children()[-1].get_style_context().add_class("muted")
        self.populate()
        window.show_all()
        self.search.set_text(self.initial_search)
        self.search.grab_focus()
        self.filter_apps(self.search)

    def populate(self) -> None:
        assert self.listbox is not None
        for app in Gio.AppInfo.get_all():
            if app.should_show() and app.get_name() and app.get_executable():
                self.entries.append((app.get_name(), app.get_executable(), app))
        self.entries.sort(key=lambda item: item[0].casefold())
        self.filter_apps(self.search)

    def filter_apps(self, _entry: Gtk.SearchEntry | None) -> None:
        if not self.listbox:
            return
        query = self.search.get_text().casefold().strip() if self.search else ""
        self.row_apps.clear()
        for child in self.listbox.get_children():
            self.listbox.remove(child)
        for name, executable, app in self.entries:
            if query and query not in name.casefold() and query not in executable.casefold():
                continue
            row = Gtk.ListBoxRow()
            self.row_apps[row] = app
            line = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=12)
            icon = app.get_icon()
            image = Gtk.Image.new_from_gicon(icon, Gtk.IconSize.DIALOG) if icon else Gtk.Image.new_from_icon_name("application-x-executable", Gtk.IconSize.DIALOG)
            line.pack_start(image, False, False, 0)
            labels = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=3)
            labels.pack_start(Gtk.Label(label=name, xalign=0), False, False, 0)
            description = app.get_description() or app.get_executable()
            detail = Gtk.Label(label=description, xalign=0, ellipsize=3)
            detail.get_style_context().add_class("muted")
            labels.pack_start(detail, False, False, 0)
            line.pack_start(labels, True, True, 0)
            row.add(line)
            self.listbox.add(row)
        self.listbox.show_all()

    def activate_row(self, _listbox: Gtk.ListBox, row: Gtk.ListBoxRow) -> None:
        app = self.row_apps.get(row)
        if app:
            try:
                app.launch([], None)
                self.quit()
            except GLib.Error as error:
                print(f"Specter launcher: {error}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--search", default="")
    options = parser.parse_args()
    raise SystemExit(AppLauncher(options.search).run([]))
