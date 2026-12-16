# Resume Specter OS

Paused on 16 December 2026 at the owner's request while Spectre Social and Admin take priority. The OS is a developer live image. Keep the Social and Admin release work independent.

## What the owner experienced

Booting from USB on a PC still feels like starting stock Debian with custom pieces added. The startup sequence lacks a coherent flow. An earlier test reached Plasma and KDE Welcome. It is unclear which image was used for the latest test. Building an ISO successfully does not settle this issue.

## First session back

1. Read the [build tracker](../BUILD_TRACKER.md), [architecture](../architecture/SPECTER_OS_ARCHITECTURE.md) and [audit](../REPOSITORY_AUDIT.md). Compare the current OS sources with `f59686b` (0.5.0-dev). The tracker records [run 10](https://github.com/hanler2026/specter-os/actions/runs/49500341780) building the replacement desktop. Physical boot remains unconfirmed.
2. Identify the USB's build and checksum. If unknown, produce a fresh test artifact and log its commit and hash. Start with a VM, then repeat on the target PC. Preserve the user's existing drives.
3. Record every screen and delay from firmware through boot menu, Plymouth, LightDM live autologin, `specter-session`, Labwc, and `specter-shell`. Capture the first unexpected screen, boot journal, display manager and session logs. Check for failed startup or a fallback session before changing designs.
4. Design one continuous branded startup and first-run experience using the root gold desktop, lock and setup references. Agree on the live preview path, installed device setup and optional cloud sign-in as separate flows. Keep recovery and diagnostics available when startup fails.
5. Verify two cold boots, launcher, Files, Settings, window behavior, networking, Bluetooth, audio, lock, reboot and shutdown. Log actual results against the artifact in the tracker. Keep installation and persistent user setup on the roadmap until the live flow works reliably.

Start with `os/build.sh`, `os/config/hooks/live/`, `os/config/includes.chroot/` and `specter-ui/native/`. Keep private Supabase and signing material out of images and logs.
