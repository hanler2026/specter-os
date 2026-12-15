#!/usr/bin/env python3
"""Native first-run and Specter Account window for the current desktop."""

from __future__ import annotations

import json
import sys
import urllib.error
import urllib.request

import gi

gi.require_version("Gtk", "3.0")
from gi.repository import Gdk, Gtk  # noqa: E402


API = "http://127.0.0.1:11435"
WALLPAPERS = {
    "Golden Mountain": "spectre-mountain-gold.jpg",
    "Obsidian Waves": "spectre-gold-waves.jpg",
}


def request(path: str, method: str = "GET", body: dict | None = None) -> tuple[int, dict]:
    payload = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(
        API + path,
        data=payload,
        headers={"Content-Type": "application/json"},
        method=method,
    )
    try:
        with urllib.request.urlopen(req, timeout=18) as response:
            raw = response.read().decode("utf-8", errors="replace")
            return response.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as error:
        raw = error.read().decode("utf-8", errors="replace")
        try:
            return error.code, json.loads(raw) if raw else {}
        except json.JSONDecodeError:
            return error.code, {"error": raw or str(error)}
    except Exception as error:
        return 0, {"error": f"Specter services are not ready: {error}"}


def apply_style() -> None:
    css = b"""
    window, .background { background: #0b0d12; color: #eee9df; }
    label { color: #eee9df; }
    .specter-title { font-size: 23px; font-weight: 700; color: #f1c15b; }
    .specter-muted { color: #aaa69d; }
    entry, combobox, textview, .view {
      background: #171b23; color: #f1eee8; border: 1px solid #343942;
      border-radius: 7px; padding: 7px;
    }
    button {
      background: #1b202a; color: #eee9df; border: 1px solid #4a4435;
      border-radius: 8px; padding: 8px 13px;
    }
    button:hover { background: #30303a; border-color: #dba83e; }
    button.suggested-action { background: #dba83e; color: #121316; font-weight: 700; }
    """
    provider = Gtk.CssProvider()
    provider.load_from_data(css)
    Gtk.StyleContext.add_provider_for_screen(
        Gdk.Screen.get_default(), provider, Gtk.STYLE_PROVIDER_PRIORITY_APPLICATION
    )


class SpecterWelcome(Gtk.Application):
    def __init__(self) -> None:
        super().__init__(application_id="org.specter.os.welcome")
        self.account_mode = "--accounts" in sys.argv
        self.window: Gtk.ApplicationWindow | None = None

    def do_activate(self) -> None:
        apply_style()
        self.window = Gtk.ApplicationWindow(application=self)
        self.window.set_title("Specter Account" if self.account_mode else "Welcome to Specter OS")
        self.window.set_default_size(760, 630 if not self.account_mode else 560)
        self.window.set_position(Gtk.WindowPosition.CENTER)
        self.window.set_icon_from_file("/usr/share/pixmaps/spectre/spectre-emblem.png")

        outer = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=18)
        outer.set_border_width(28)
        self.window.add(outer)

        brand = Gtk.Box(orientation=Gtk.Orientation.HORIZONTAL, spacing=14)
        emblem = Gtk.Image.new_from_file("/usr/share/pixmaps/spectre/spectre-emblem.png")
        emblem.set_pixel_size(62)
        brand.pack_start(emblem, False, False, 0)
        heading = Gtk.Box(orientation=Gtk.Orientation.VERTICAL, spacing=4)
        title = Gtk.Label(xalign=0)
        title.set_markup('<span class="specter-title">SPECTER OS</span>')
        subtitle = Gtk.Label(label="Your Specter device and connected account", xalign=0)
        subtitle.get_style_context().add_class("specter-muted")
        heading.pack_start(title, False, False, 0)
        heading.pack_start(subtitle, False, False, 0)
        brand.pack_start(heading, True, True, 0)
        outer.pack_start(brand, False, False, 0)

        if self.account_mode:
            intro = Gtk.Label(
                label="Sign in to your Specter Account to sync your profile and use cloud apps. This does not create an email inbox.",
                xalign=0,
                wrap=True,
            )
        else:
            intro = Gtk.Label(
                label="Create a Specter Account to sync your profile and use cloud apps, or continue offline. Your device login works separately.",
                xalign=0,
                wrap=True,
            )
        intro.get_style_context().add_class("specter-muted")
        outer.pack_start(intro, False, False, 0)

        form = Gtk.Grid(column_spacing=12, row_spacing=12)
        form.set_column_homogeneous(False)
        outer.pack_start(form, False, False, 0)

        self.name = Gtk.Entry()
        self.name.set_placeholder_text("Display name")
        self.email = Gtk.Entry()
        self.email.set_placeholder_text("Email address (Gmail, Yahoo, or another provider)")
        self.email.set_input_purpose(Gtk.InputPurpose.EMAIL)
        self.password = Gtk.Entry()
        self.password.set_placeholder_text("Specter Account password")
        self.password.set_visibility(False)
        self.password.set_input_purpose(Gtk.InputPurpose.PASSWORD)

        if not self.account_mode:
            form.attach(Gtk.Label(label="Name", xalign=1), 0, 0, 1, 1)
            form.attach(self.name, 1, 0, 1, 1)
        form.attach(Gtk.Label(label="Email", xalign=1), 0, 1, 1, 1)
        form.attach(self.email, 1, 1, 1, 1)
        form.attach(Gtk.Label(label="Password", xalign=1), 0, 2, 1, 1)
        form.attach(self.password, 1, 2, 1, 1)

        self.wallpaper = Gtk.ComboBoxText()
        for label in WALLPAPERS:
            self.wallpaper.append_text(label)
        self.wallpaper.set_active(0)
        self.mode = Gtk.ComboBoxText()
        self.mode.append("hybrid", "Hybrid AI")
        self.mode.append("off", "AI off")
        self.mode.set_active_id("hybrid")
        if not self.account_mode:
            form.attach(Gtk.Label(label="Wallpaper", xalign=1), 0, 3, 1, 1)
            form.attach(self.wallpaper, 1, 3, 1, 1)
            form.attach(Gtk.Label(label="Starting mode", xalign=1), 0, 4, 1, 1)
            form.attach(self.mode, 1, 4, 1, 1)

        self.status = Gtk.Label(label="", xalign=0, wrap=True, selectable=True)
        self.status.set_line_wrap(True)
        outer.pack_start(self.status, True, True, 0)

        actions = Gtk.FlowBox()
        actions.set_selection_mode(Gtk.SelectionMode.NONE)
        actions.set_max_children_per_line(3)
        actions.set_column_spacing(8)
        actions.set_row_spacing(8)
        outer.pack_start(actions, False, False, 0)

        signin = Gtk.Button(label="Sign in")
        signup = Gtk.Button(label="Create Specter Account")
        signup.get_style_context().add_class("suggested-action")
        signin.connect("clicked", self.authenticate, "signin")
        signup.connect("clicked", self.authenticate, "signup")
        actions.add(signin)
        actions.add(signup)

        if not self.account_mode:
            offline = Gtk.Button(label="Continue offline")
            offline.connect("clicked", self.continue_offline)
            actions.add(offline)
            finish = Gtk.Button(label="Finish setup")
            finish.connect("clicked", self.finish_setup)
            actions.add(finish)
        else:
            signout = Gtk.Button(label="Sign out")
            signout.connect("clicked", self.sign_out)
            actions.add(signout)
            close = Gtk.Button(label="Close")
            close.connect("clicked", lambda *_: self.window.close())
            actions.add(close)

        self._load_profile()
        self.window.show_all()

    def _load_profile(self) -> None:
        status, result = request("/api/account/profile")
        if status < 300:
            profile = result.get("profile", {})
            self.name.set_text(profile.get("display_name", ""))
            self.email.set_text(profile.get("email", ""))
        session_status, session = request("/api/account/session")
        if session_status < 300 and session.get("authenticated"):
            self.status.set_text(f"Signed in as {session.get('user', {}).get('email', 'Specter Account')}.")
        elif status == 0:
            self.status.set_text(result.get("error", "Specter services are not ready."))

    def authenticate(self, _button: Gtk.Button, action: str) -> None:
        email = self.email.get_text().strip()
        password = self.password.get_text()
        if not email or len(password) < 8:
            self.status.set_text("Enter your email and a password of at least 8 characters.")
            return
        self.status.set_text("Connecting to your Specter Account…")
        _status, result = request(
            "/api/account/auth",
            "POST",
            {
                "action": action,
                "email": email,
                "password": password,
                "display_name": self.name.get_text().strip(),
            },
        )
        self.password.set_text("")
        if result.get("ok"):
            self.status.set_text(result.get("message", "Signed in to your Specter Account."))
            return
        self.status.set_text(result.get("error", "Could not sign in to your Specter Account."))

    def continue_offline(self, _button: Gtk.Button) -> None:
        _status, result = request(
            "/api/account/profile",
            "POST",
            {
                "display_name": self.name.get_text().strip() or "Specter User",
                "account_type": "local",
                "mark_setup_complete": False,
            },
        )
        self.status.set_text("Offline profile saved on this Linux account." if result.get("ok") else result.get("error", "Could not save the offline profile."))

    def finish_setup(self, _button: Gtk.Button) -> None:
        mode = self.mode.get_active_id() or "hybrid"
        request("/api/config", "POST", {"mode": mode, "enabled": mode != "off"})
        wallpaper_name = WALLPAPERS.get(self.wallpaper.get_active_text() or "", "spectre-mountain-gold.jpg")
        request("/api/system/wallpaper", "POST", {"path": f"/usr/share/backgrounds/spectre/{wallpaper_name}"})
        _status, result = request("/api/account/profile", "POST", {"mark_setup_complete": True})
        if not result.get("ok"):
            self.status.set_text(result.get("error", "Could not finish setup."))
            return
        self.window.close()

    def sign_out(self, _button: Gtk.Button) -> None:
        _status, result = request("/api/account/logout", "POST", {})
        self.status.set_text(result.get("message", result.get("error", "Signed out.")))


if __name__ == "__main__":
    raise SystemExit(SpecterWelcome().run(sys.argv[:1]))
