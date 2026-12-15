# Specter OS build tracker

**Purpose:** Keep the intended product, current implementation, completed work, and next engineering gates in one place. Update this file when a change is completed or a milestone is verified.

**Product goal:** Build Specter as a real, installable Linux operating system with its own native startup, first-run account flow, desktop shell, system services, application experience, update path, and recovery tools. Debian and the Linux kernel are the foundation; Specter must own the user experience instead of appearing as an app launched inside a generic desktop.

## Current state

The repository builds a Debian Trixie AMD64 **live USB image**. Commit `f59686b` replaces the previous KDE session with LightDM -> Labwc Wayland compositor -> Specter GTK Layer Shell desktop. GitHub Actions run #10 built the ISO, verified its checksum, and uploaded the artifact successfully. That exact artifact still needs a physical boot test on the user's PC. The image has no installer, permanent user setup, or recovery system; `--debian-installer none` is configured.

### Physical boot result and acceptance failure

On 2026-12-15 the user booted an earlier image on another PC, signed in with the temporary local credentials, and reached a KDE/Plasma splash and KDE Welcome Center. That image booted but **failed the Specter product requirement** because the desktop was visibly KDE. Commit `f59686b` removes KDE/Plasma packages and starts Specter Shell as a direct Labwc-managed Wayland session. The resulting ISO passed CI build and checksum validation; physical acceptance is pending.

The design references define the experience: `Spectre OS Setup Flow Collage.png`, `Spectre OS Golden Mountain Lock Screen.png`, `Spectre OS Golden Mountain Desktop.png`, `Spectre OS Golden Glass Desktop.png`, `Spectre OS Golden Settings Dashboard.png`, and `Spectre OS File Manager Dashboard.png`. They are visual/interaction specifications. The built image now contains a native wallpaper, panel, app rail, live status cards, dock, launcher, Files, Settings, and lock command. Physical validation is pending; setup, full network/device controls, store, and account integration still need engineering.

The live image creates a temporary local Linux user named `specter`. This account is for the live session only. It is unrelated to a user's Specter Account credentials.

### Earlier and current work

- Commit `5c25d0f` removed the live image's `noautologin` boot flag and configured LightDM auto-login. That change did not replace KDE/Plasma. The current working tree restores an explicit local login (`specter` / `live`) and selects the Specter Wayland session.
- The user's successful manual sign-in with username `specter` and password `live` confirms the earlier login prompt was usable. Those are temporary Debian Live credentials, not a Specter Account and not a permanent installed-user flow.
- The GitHub ISO run for `5c25d0f` only changed login behavior. Do not use that older ISO to judge or claim the new Specter desktop.
- The current native and web account screens have been relabelled **Specter Account** and generic account errors no longer expose the cloud provider. This improves the current account prototype; it does not turn it into a system login or a completed shell-integrated onboarding flow.
- The current working tree removes KDE packages and KDE launch commands, installs Labwc and GTK Layer Shell, and runs `specter-shell` as the Labwc session client. It adds native desktop surfaces, a launcher, Files, Settings, a branded screen lock, Labwc key bindings, and desktop file associations.
- The app hub now opens the app launcher instead of presenting a large GTK control-center window. Specter Welcome no longer says the OS is a Debian desktop. The browser starts at a blank page instead of opening the web dashboard as a substitute desktop.
- Native device controls currently open NetworkManager, Bluetooth, and audio tools where installed. Specter Settings states that display controls, Specter Store, and signed updates are not ready rather than implying they work.

## Account and cloud model

The login before the desktop is a local Linux/PAM session. It must work offline and must not depend on email, a cloud account, or network access.

After the desktop starts, the intended customer-facing flow is **Create your Specter Account** or **Sign in**. Users should see Specter terminology, not Supabase. Supabase is currently an implementation detail behind the account and cloud CRM services:

- The image configuration contains a Supabase project URL and a public `anon` key. No service-role key is included in the image.
- The local account service exchanges credentials with Supabase Auth and stores the resulting session with user-only file permissions.
- CRM requests use the signed-in user's token and depend on row-level security policies in the SQL migrations.
- The repository includes migrations, but the GitHub ISO workflow does not apply them to the hosted project. Deployment and Auth settings still need to be checked in Supabase.
- The Auth health endpoint returned HTTP 200 during this investigation. That confirms the configured Auth service is reachable; it does not verify account creation, deployed CRM tables, email delivery, or row-level security in the hosted project.
- An email address from Gmail, Yahoo, or another provider can be an account identifier. This project does not operate an email inbox or mail server. Account verification/reset email delivery needs a separately configured mail service or provider.

The admin companion must never contain a Supabase service-role key. Admin operations need a trusted server-side API or Edge Functions, explicit admin roles, row-level security, audit records, and narrowly scoped authorization before a privileged APK is built.

## Distribution and ecosystem design

- **Operating-system updates:** GitHub Actions can build and test signed Debian packages. A client updater should consume a signed APT repository (`InRelease`/`Release` metadata and package signatures), verify it with a Specter signing key, then use Debian's package tools for install and rollback. GitHub Releases can distribute test builds; they are not, by themselves, a secure update protocol. Keep signing keys outside the public repository and outside the ISO.
- **Specter applications:** publish native `.deb` packages in the signed repository, or sandboxed Flatpak applications in a signed OSTree remote. The app catalogue should install from these trusted sources and show version, publisher, permissions, and update status. The current Store screen is only a prototype and must not claim that it installs arbitrary native apps.
- **Admin companion:** the existing Android companion is a local WebView prototype with remote requests disabled. First define admin roles and a backend API; the APK should authenticate an administrator and request narrow, audited actions. Never embed a database service key, OS package signing key, or unrestricted shell endpoint in the APK.
- **People and messaging:** the migrations include user profiles and a message table, but the current native OS does not have a complete people/social service. Add contact discovery, invites, message delivery, reporting/blocking, privacy defaults, and row-level policies as separate reviewed milestones. A profile email address is not a mailbox.
- **Wi-Fi and Bluetooth:** the image includes NetworkManager, BlueZ, Bluetooth utilities, and several Debian firmware packages. This provides a sensible driver/service baseline, not a guarantee for every wireless chipset. Verify scanning, connection, pairing, reconnect, suspend/resume, and firmware behavior on QEMU and a declared physical-device matrix.

The intended update flow is:

```text
Specter source -> GitHub Actions -> signed packages and repository metadata
                                      -> Specter updater verifies signatures
                                      -> Debian package manager installs update
```

The admin flow is separate:

```text
Admin APK -> authenticated admin API -> role check and audit -> narrow account action
```

## Delivery milestones

| Milestone | Status | Completion gate |
| --- | --- | --- |
| Repository, build, and source audit | In progress | Keep one documented source of truth; each GitHub build passes source/package checks and publishes an ISO plus checksum. |
| Reliable live preview boot | CI ISO build passed; physical retest pending | Boot the exact current artifact in a Wayland VM and on hardware; reach the desktop reliably; verify networking and shutdown/reboot. |
| Specter-native desktop | Built in CI; physical retest pending | Boot directly into the Specter shell without KDE/Plasma or a browser desktop; validate app windows, focus, lock, logout, wallpaper, and recovery on hardware. Labwc remains the underlying compositor. |
| First-run local setup and Specter Account | Partial prototype | Native onboarding creates a local user; cloud account creation/sign-in is separately optional, works with correct confirmation behavior, and has recovery/error states. The account flow must not name its backend provider. |
| Wi-Fi, Bluetooth, audio, and devices | Partial integration | NetworkManager, BlueZ, PipeWire, and firmware support are exposed through Specter-native settings; verify scan, connect, disconnect, pair, reconnect, and common hardware in VM and on supported physical machines. |
| Native apps and app catalogue | Partial prototype | First-party apps use stable OS service interfaces; app installs have source, permissions, updates, and removal behavior documented. |
| Signed OS and app updates | Not started | Publish signed Debian packages and repository metadata, verify signatures on clients, support staged updates and recovery/rollback. GitHub can host build artifacts or repository files, but an updater must verify signatures and versions rather than blindly install arbitrary release assets. |
| CRM and user ecosystem | Partial cloud foundation | Apply and validate migrations, enforce per-user access, provide native account/CRM flows, and define safe sharing, messaging, reporting, and abuse controls. |
| Admin companion APK | Not started | Define authorized admin tasks and roles; build a client only after secure server-side admin endpoints and audit logging exist. |
| Installer, recovery, and release | Not started | Support a clean install, account creation, disk/encryption choices, boot repair/recovery, update/rollback, and documented hardware requirements. |

## Immediate work sequence

1. Build the current working tree through GitHub Actions and boot that exact ISO in a Wayland VM and on the user's PC. Fix shell or compositor failures before adding features.
2. Validate the Specter desktop, app launcher, Files, Settings, wallpaper, lock, keyboard shortcuts, window behavior, Wi-Fi, Bluetooth, audio, shutdown, and restart.
3. Use the supplied mockups as requirements for a first-run local account flow, setup, full settings, file manager, store, and account experience. Validate real behavior rather than using reference images as screens.
4. Finish and validate the relabelled **Specter Account** signup/sign-in flow, including email-confirmation, recovery, offline, and unavailable-service states; retain provider-specific configuration only in developer documentation.
5. Verify the Supabase migrations and email-confirmation setup in the hosted project without exposing service-role credentials. Add an automated deployment only with a safe secret-management plan and explicit environment boundaries.
6. Design the signed update repository and admin API as separate trust boundaries; do not ship privileged credentials in the OS or APK.
7. Implement the installer, recovery path, and release hardware matrix only after live-boot and desktop milestones are repeatable.

## Build and verification record

| Date | Change or verification | Result |
| --- | --- | --- |
| 2026-12-15 | Inspected live boot configuration and cloud account wiring; updated live preview to auto-start the temporary desktop session in commit `5c25d0f`, and relabelled current account screens as Specter Account. | Local Python and Node source checks passed. GitHub ISO build is in progress; no result or hardware boot claim until it completes and is tested. The account screens remain a partial prototype. |
| 2026-12-15 | User booted the prior ISO on a second PC, logged in, and reported the Plasma splash and KDE Welcome Center. Reviewed the supplied desktop, lock screen, settings, file manager, and setup references. | Image boot and local login succeeded. Acceptance failed because KDE Plasma remained the active desktop. The login change in `5c25d0f` does not fix this. |
| 2026-12-15 | Pushed commit `f59686b` to `main`; replaced the KDE session source with Labwc and a Specter Wayland shell, launcher, Files, Settings, branded lock entry point, and direct session startup. | GitHub Actions run [#10](https://github.com/hanler2026/specter-os/actions/runs/49500341780) passed source/package checks, ISO build, checksum verification, and artifact upload. Artifact: `specter-os-developer-iso` (~2.46 GB). The old Plasma ISO remains unsuitable; the new artifact still needs physical boot acceptance. |

