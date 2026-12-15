# Specter OS repository audit

**Updated:** 2026-12-15

This audit distinguishes what is implemented in source from what has been built, booted, or validated. The requested product is a native Specter OS experience on a Linux kernel and Debian package foundation. It is not a web page shown as the desktop.

## Boot and desktop

- The existing physical test used an earlier ISO. It booted and accepted the temporary local login, then displayed KDE Plasma and KDE Welcome Center. That ISO did not meet the product requirement.
- Commit `f59686b` replaces the KDE package set and `startplasma-wayland` with a LightDM session that launches `labwc --session specter-shell`.
- Labwc is currently the Wayland compositor beneath the session. The visible desktop is implemented by Specter GTK Layer Shell surfaces: wallpaper, panel, app rail, live CPU/memory/storage cards, dock, and power menu. The app launcher, Files, and Settings are separate native GTK applications.
- GitHub Actions run [#10](https://github.com/hanler2026/specter-os/actions/runs/49500341780) passed source checks, Debian package checks, ISO construction, checksum verification, and artifact upload. Physical retest of that exact artifact remains pending.
- The live image still has no installer, permanent local-user setup, recovery flow, or tested update/rollback system. The temporary `specter` / `live` device login is not a Specter Account.

## Application and system integration

- The launcher discovers installed desktop applications. Labwc provides window placement, focus, keyboard shortcuts, and Wayland sessions; Specter supplies the user-facing desktop surfaces and first-party app windows.
- Specter Files browses local and mounted volumes, navigates paths, opens files through registered handlers, and creates folders. Specter Settings currently changes the bundled wallpaper and opens the installed network, Bluetooth, and sound controls. Display adjustment and several deeper device controls are still incomplete.
- The existing Specter account and CRM clients use a local Python service and web UI for some flows. The account app is not device login; it does not create a mail inbox. Supabase/cloud migrations and hosted Auth/RLS configuration must be deployed and validated separately.
- The app store has no signed Specter package repository yet. GitHub Actions can host build artifacts, but a secure OS updater still needs signed repository metadata, client verification, staging, and rollback.
- Wine and Flatpak provide app-specific Linux compatibility paths. Waydroid is not in the base image. No universal compatibility is claimed for Windows, Android, macOS, or iOS applications.
- The admin Android app has no authorized admin backend. It must not contain database service keys, signing keys, or unrestricted system controls.

## Build and validation

- `.github/workflows/build-iso.yml` builds a Debian Trixie AMD64 live ISO and publishes an ISO, checksum, and build metadata. The image does not contain Debian Installer and is not a permanent installable release.
- The build copies first-party source into `/opt/specter`, installs the declared Debian package set, configures LightDM and the Specter Wayland session, and stages public cloud configuration. The ignored credentials file is excluded; a service-role key must never ship in an image.
- Package availability and source checks run before the expensive ISO build. A successful source check or ISO build cannot verify real Wi-Fi/Bluetooth hardware, multi-monitor behavior, suspend/resume, or the physical boot experience.

## Current delivery gates

| Gate | State | Evidence required to complete |
| --- | --- | --- |
| Specter desktop starts without KDE/Plasma | Source change in working tree | GitHub ISO succeeds; inspect boot/session logs; physical boot shows only Specter desktop |
| Shell and first-party app behavior | Implemented in source, not visually validated | Test launcher, window focus, Files, Settings, wallpaper, lock, logout, power, and shell recovery in VM and hardware |
| Wi-Fi, Bluetooth, audio, display | Partial integration | Test scanning, connect/disconnect, pair/reconnect, audio devices, display modes, and suspend/resume on declared hardware |
| Specter Account and CRM | Partial cloud integration | Deploy SQL migrations; confirm signup/sign-in/confirmation and per-user row-level security in hosted project |
| App catalogue and OS updates | Not implemented | Signed package repository, app metadata, verifier, staged install, rollback, and update UI |
| Install, local user, recovery | Not implemented | First-run installer, persistent user creation, disk choices, recovery, and clean-install testing |
| Admin companion | Not implemented | Server-authorized admin roles, narrow API actions, and audit logging |

## Immediate sequence

1. Run the source/package checks and GitHub image build for the native Specter session changes.
2. Boot that exact artifact in a Wayland-capable VM and on the user’s PC. Fix startup failures before feature additions.
3. Polish the shell and validate the launcher, Files, Settings, network controls, account flow, lock, and power actions.
4. Build the local-user setup and install/recovery path. Keep cloud sign-in separate from local device authentication.
5. Implement the signed package/update service and the Specter store against the same trusted package source.
6. Advance to a Specter-owned compositor only after its Wayland, XWayland, GPU, multi-monitor, input, lock, accessibility, and suspend requirements pass the hardware gate.

## Audit limits

This document records source changes and known gaps. CI certifies that an ISO was built and checksummed; it does not certify physical hardware features. The KDE/Plasma finding describes the previously tested ISO; the newer Labwc/Specter shell artifact still requires a physical retest.
