# Specter OS

Specter OS is being engineered as a native desktop operating system with a Specter-owned user experience, built on the Linux kernel and Debian’s hardware and package foundations. The desktop must start directly into the Specter session; a browser page is not the desktop.

The current AMD64 developer image uses LightDM for the local login, Labwc as its Wayland compositor, and a first-party GTK Layer Shell desktop with Specter wallpaper, panel, app rail, live system cards, dock, launcher, Files, and Settings. The session no longer installs or starts KDE Plasma. Labwc is a compositor underneath the Specter session; it does not provide the visible Specter shell. The longer-term architecture still calls for a Specter-owned compositor after its hardware, window-management, security, accessibility, and recovery requirements are met.

Read the [architecture blueprint](docs/architecture/SPECTER_OS_ARCHITECTURE.md) for the product design and delivery phases. The [repository audit](docs/REPOSITORY_AUDIT.md) records current inconsistencies and implementation gaps.

## Current implementation

- Debian 13 Trixie live-build configuration, targeting AMD64.
- LightDM local login followed by a first-party GTK Layer Shell desktop session on Wayland.
- Native Specter Files and Settings apps, an installed-app launcher, app dock, status cards, wallpaper, and keyboard shortcuts.
- Supabase email/password login and a starter cloud CRM backed by user-scoped row-level security.
- Local Python account/CRM gateway. Some account, CRM, store, and AI views still use web UI and are not yet native Specter applications.
- Supplied Specter branding, wallpapers, and desktop/login/settings mockups.
- Installer, first-run local-user setup, signed update and app repositories, complete display controls, and the final Specter compositor are not implemented yet. The image is a live session and does not persist installed-system changes by default.
- Wine, Flatpak, AI, mobile, trading, and developer integrations have different levels of completion. Waydroid is not installed in the base image. Compatibility does not mean every Windows, Android, macOS, or iOS app will run.

The live USB uses the temporary device login `specter` / `live`. This is separate from a Specter Account. An email address can be used in the cloud account app; this project does not provide an email inbox or mail server.

## Image build

The image build needs Linux with internet access, several gigabytes of free space, and Debian live-build dependencies. It does not run directly on Windows. From Debian or Ubuntu:

    sudo apt-get update
    sudo apt-get install -y live-build debootstrap debian-archive-keyring squashfs-tools xorriso isolinux syslinux-common syslinux-efi grub-pc-bin grub-efi-amd64-bin mtools dosfstools
    sudo ./os/build.sh

On Windows, use Docker Desktop or WSL2 with a Linux distribution:

    .\scripts\build-windows.ps1

The helper writes a developer ISO and SHA-256 file under dist/. The image does not include an installer or permanent local-user setup; it is for live-session testing only.

After downloading the ISO and checksum together, verify them from the folder containing both files with `sha256sum -c specter-os-*.sha256`.

The live preview uses username `specter` and password `live` for its temporary device session. They are not Specter Account credentials.

GitHub Actions contains the **Build Specter OS Developer ISO** workflow. It runs repository and package-index checks, builds the live image, verifies the checksum, and publishes the ISO, checksum, and build metadata as the `specter-os-developer-iso` artifact. A passing build does not by itself confirm successful boot on physical hardware; use the Actions run and artifact for each revision, then boot that exact image.

## Supabase setup

The image reads only the public authentication endpoint URL and client key from os/config/includes.chroot/etc/specter/cloud.json. After the desktop starts, the account app sends email/password requests to the configured cloud identity service; a successful session authorizes CRM requests protected by row-level security. This does not authenticate the device login. Never include service-role or secret keys in the image, app bundle, repository, or browser code.

For a new cloud project, apply these migrations in order in the SQL editor:

    supabase/migrations/001_init_spectre_cloud.sql
    supabase/migrations/002_specter_crm.sql
    supabase/migrations/003_private_profiles.sql

If migration 001 is already installed, apply 002 and 003. The GitHub ISO workflow does not deploy cloud migrations or change hosted authentication settings. Signup needs a reachable configured service. Email confirmation depends on that service’s settings; this project does not provide SMTP or a mailbox service. Cloud identity does not replace the local device login.

## Run the web development preview

    python .\specter-ui\launch_preview.py

This runs the web UI and local gateway for development. It does not emulate system boot, the native desktop, installer, or hardware support.

## Project map

- os/: Debian live-build configuration, package list, boot branding, and build hooks
- specter-ui/: native desktop/session apps and separate web app views
- specter-ai/: local gateway, account/CRM clients, AI, and system-control integrations
- supabase/: cloud schema migrations and policies
- specter-bridge/: compatibility launcher prototype
- specter-mobile/: optional mobile companion project
- specter-studio/: optional developer-agent project
- wall-street-edge/: separate trading product prototype
- scripts/ and .github/: local/container/CI build helpers
