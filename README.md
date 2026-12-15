# Specter OS

Specter OS is being engineered as a native desktop operating system built on Debian. The product goal is an original Specter boot/login experience, Wayland compositor and desktop shell, system services, native applications, application catalogue, updates, and recovery tools, with Debian/Linux providing the kernel, drivers, and proven low-level services underneath.

The project is currently a prototype. The image configuration still uses KDE Plasma Wayland and LightDM; the repo does not yet contain the Specter compositor, shell, complete system-service layer, signed package repository, or a validated installer. The older HTML desktop remains as a prototype only. Chromium is not the target desktop shell.

Read the [architecture blueprint](docs/architecture/SPECTER_OS_ARCHITECTURE.md) for the product design and delivery phases. The [repository audit](docs/REPOSITORY_AUDIT.md) records current inconsistencies and implementation gaps.

## Current prototype

- Debian 13 Trixie live-build configuration, targeting AMD64.
- LightDM login and a Plasma Wayland session as a temporary native desktop baseline.
- First-party GTK welcome and app-hub prototypes.
- Supabase email/password login and a starter cloud CRM backed by user-scoped row-level security.
- Local Python gateway and system-control prototypes.
- Supplied Specter branding, wallpapers, and desktop/login/settings mockups.
- Wine, Flatpak, Waydroid, AI, mobile, trading, and developer integrations exist at varying prototype maturity. Waydroid is not installed in the base image. They are not a promise that every Windows, Android, macOS, or iOS app works.

The live USB automatically enters a temporary local `specter` Linux session. That local account is separate from Specter ID. A Gmail/Yahoo/other email address can be used later in the Specter account app; it does not provide a Specter mailbox. The repository does not contain a Specter mail service.

## Image build

The image build needs Linux with internet access, several gigabytes of free space, and Debian live-build dependencies. It does not run directly on Windows. From Debian or Ubuntu:

    sudo apt-get update
    sudo apt-get install -y live-build debootstrap debian-archive-keyring squashfs-tools xorriso isolinux syslinux-common syslinux-efi grub-pc-bin grub-efi-amd64-bin mtools dosfstools
    sudo ./os/build.sh

On Windows, use Docker Desktop or WSL2 with a Linux distribution:

    .\scripts\build-windows.ps1

The helper writes a developer ISO and SHA-256 file under dist/. The repository currently configures Debian Installer as none and does not include an installer. Installation is not supported until an installer has been implemented and validated.

After downloading the ISO and checksum together, verify them from the folder containing both files with `sha256sum -c specter-os-*.sha256`.

The live preview should open the desktop automatically as the temporary `specter` Linux user. If a login prompt appears, the fallback Debian Live demonstration credentials are username `specter` and password `live`. They are local Linux credentials, not a Specter ID or Supabase password, and this image does not install an operating system or create a permanent user.

GitHub Actions contains the **Build Specter OS Prototype ISO** workflow. It runs repository and Debian package-index checks before the image build, verifies the ISO checksum, and publishes the ISO, checksum, and build metadata as the `specter-os-prototype-iso` artifact. Pushing changes does not mean the image has been built, booted, or hardware-tested; review that workflow's logs and artifact. This image still opens a Plasma desktop while the Specter compositor and shell are being engineered.

## Supabase setup

The image reads only the public Supabase project URL and anon key from os/config/includes.chroot/etc/specter/cloud.json. After the desktop starts, the local account app sends email/password requests to Supabase Auth; a successful session then authorizes CRM requests protected by the SQL row-level security policies. This does not authenticate the Linux desktop session. Never include service-role or secret keys in the image, app bundle, repository, or browser code.

For a new project, apply these migrations in order in the Supabase SQL Editor:

    supabase/migrations/001_init_spectre_cloud.sql
    supabase/migrations/002_specter_crm.sql
    supabase/migrations/003_private_profiles.sql

If migration 001 is already installed, apply 002 and 003. The GitHub ISO workflow does not deploy these migrations or change Supabase Auth settings; the cloud schema must be applied in the Supabase project. Signup requires network access and a configured Supabase project. Email confirmation depends on Supabase Auth settings; the repo does not provide SMTP or a mailbox service. Specter ID is cloud-app identity and does not replace the local Linux user/password.

## Run the web prototype

    python .\specter-ui\launch_preview.py

This previews the current web UI and local gateway. It does not emulate system boot, the native desktop, installer, kernel, or hardware support.

## Project map

- os/: Debian live-build configuration, package list, boot branding, and build hooks
- specter-ui/: native GTK prototypes and web UI prototypes
- specter-ai/: local gateway, account/CRM clients, AI, and system-control prototypes
- supabase/: cloud schema migrations and policies
- specter-bridge/: compatibility launcher prototype
- specter-mobile/: optional mobile companion project
- specter-studio/: optional developer-agent project
- wall-street-edge/: separate trading product prototype
- scripts/ and .github/: local/container/CI build helpers
