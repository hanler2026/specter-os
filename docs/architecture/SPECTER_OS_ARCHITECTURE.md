# Specter OS architecture

- **Status:** engineering baseline for the first native desktop release
- **Platform target:** x86-64 PCs (AMD64), Debian 13 Trixie foundation
- **Product name:** Specter OS
**Purpose:** make the project build a coherent operating-system product, rather than treating a web app or a stock desktop environment as the product.

## Product definition

Specter OS is a Debian-based desktop operating system with its own boot presentation, login experience, Wayland compositor, desktop shell, system services, native applications, application catalogue, and release process. Debian and Linux remain the reliable foundation under that experience. The user should arrive at a Specter-branded login and Specter desktop, without a browser acting as the desktop shell.

The operating-system experience is the system as a whole: boot, session, hardware integration, applications, updates, recovery, and consistent security boundaries. A new kernel is not required to make the product original. We will maintain our own Linux kernel configuration and package pipeline, and carry a source branch or patches when a concrete hardware or product requirement justifies them. We will not write a general-purpose kernel from scratch.

Kernel source management is still part of the product. At the kernel milestone, establish a Specter-owned tracking branch for the Debian kernel source and keep its upstream/debian sync points, configuration, packaging metadata, and patch history reviewable. The first bootable images should continue using Debian's signed kernel packages until Specter's own package build and upgrade path have passed the same boot and security gates.

Using Linux does not require showing Debian's desktop. The target boot path is:

    UEFI or BIOS -> GRUB -> Specter Plymouth boot screen -> systemd services
    -> Specter login screen -> Specter Wayland compositor and shell
    -> native Specter applications and compatible Linux applications

The boot and login presentation will be branded, while the kernel, boot services, and hardware foundation continue to use established Linux components.

## Product principles

1. **Native desktop first.** The desktop, launcher, task switching, notifications, settings, and system controls are native Wayland clients and compositor features. Chromium may be a normal browser or host a clearly labelled web application; it must never be the desktop shell.
2. **A coherent platform.** Settings, hardware controls, updates, accounts, and app installation use versioned service interfaces and the same permissions model.
3. **Use proven foundations.** Reuse the kernel, drivers, systemd, PAM, logind, udev, NetworkManager, PipeWire, Mesa, Wayland protocols, portals, and Debian packaging where they are mature. Build the Specter-facing product layer ourselves.
4. **Earn compatibility claims.** App compatibility is measured per runtime and per application. A supported runtime does not mean every app works.
5. **Ship in bootable slices.** Each release gate must boot in a virtual machine and be installable or clearly labelled live-only before new feature divisions expand.
6. **Protect system boundaries.** A regular desktop app does not get root access. Privileged operations go through narrowly scoped services and PolicyKit authorization.

## Target architecture

### 1. Kernel and hardware

- Start from Debian's maintained Linux kernel packages for AMD64, firmware packages, and upstream drivers.
- Establish a separate Specter kernel-source repository with a Debian-tracking branch when kernel source work begins; do not copy the full kernel tree into this desktop repository.
- Track Specter's kernel policy and configuration in source control. Record each kernel source version, configuration, patch set, build toolchain, package version, and boot test result.
- When custom kernel changes are needed, build Debian-integrated kernel packages and publish them in the Specter repository. Debian Live Build expects kernel packages to be integrated with Debian packaging and also requires the live image's initramfs and filesystem support. See the [Debian Live Manual's custom-kernel guidance](https://live-team.pages.debian.net/live-manual/html/live-manual/customizing-package-installation.en.html).
- Develop a kernel patch only for a defined hardware, security, or product need. Keep patches reviewable and upstream them when practical.
- Do not fork large driver trees or promise all-PC compatibility. Maintain a published hardware support matrix.

### 2. Boot, login, and initialization

- Reuse GRUB, initramfs-tools, systemd, PAM, logind, udev, and Plymouth.
- Create a Specter Plymouth theme and a first-party login design that authenticates local machine accounts through PAM.
- Keep local device login independent of a Specter Account. A cloud-account password must never be written to the Linux password database or used as the machine's PAM password.
- A branded login screen does not have to replace PAM or the display-manager protocol. First use an established session manager, then replace its visible greeter with Specter's own interface once the login flow is stable.
- The installed system must create a real local user with an installer-chosen password. The live USB's documented demonstration credentials must never become the installed account's credentials.

### 3. Core Linux services

Reuse Debian's systemd, dbus, udev, logind, NetworkManager, PipeWire/WirePlumber, Mesa/DRM, XWayland, Linux-PAM, and desktop portals. These services already provide the low-level behavior expected by Linux hardware and apps. Specter owns the integration and user experience around them.

The base image should contain only components required for boot, recovery, the Specter desktop, and essential tools. Heavy developer tools, AI model servers, trading software, Android images, and optional compatibility runtimes should be installed as explicit optional components rather than downloaded from unpinned network scripts while building the base ISO.

### 4. Specter platform services and APIs

Implement user/session services in Rust where it improves safety and maintainability; keep Python for prototypes and non-critical integrations until a stable replacement is justified.

- Use D-Bus for typed local desktop and system-service contracts.
- Use systemd user services for per-session services and system units for narrowly privileged work.
- Use PolicyKit for interactive authorization. The privileged surface should be small, audited, and command-specific.
- Define versioned interfaces for configuration, devices, updates, notifications, account state, and application installation.
- Store machine configuration under /etc/specter, machine state under /var/lib/specter, and per-user preferences under the XDG configuration and data directories.
- Validate configuration against schemas. Do not make a browser-facing HTTP gateway the long-term interface for privileged system controls.

The existing local HTTP gateway and web control surfaces are prototypes. They can remain useful for CRM and web-app development, but hardware, power, package installation, and other system changes must move to the service APIs above before a product release.

### 5. Graphics, compositor, and desktop shell

The product must have a Specter-owned compositor and shell. They will speak standard Wayland protocols so existing Linux applications can run without knowing about Specter-specific internals.

- **Compositor prototype:** build a Specter compositor in Rust using [Smithay](https://docs.rs/smithay/latest/smithay/) as the leading prototype, and compare it with [wlroots](https://packages.debian.org/search?keywords=wlroots&suite=trixie), which Debian packages for Trixie. Both are compositor building blocks; neither supplies the complete Specter desktop.
- **Decision gate:** lock the compositor dependency only after a feature spike proves DRM/KMS output, input through libinput, xdg-shell windows and popups, layer-shell surfaces, XWayland, multi-monitor scaling, screen locking, screenshots/portals, GPU rendering, and suspend/resume in QEMU and on representative AMD, Intel, and NVIDIA hardware.
- **Shell and first-party desktop clients:** use Qt Quick/QML for the first shell and system-app prototypes. This is a provisional UI toolkit choice; keep compositor protocols independent of the toolkit.
- **Shell responsibilities:** panel/dock, launcher and search, window/task switching, workspaces, status area, notifications, wallpaper, lock flow, accessibility entry points, and session actions.
- **Session entry:** the final image starts the Specter compositor and shell directly. KDE Plasma, GNOME, labwc, or a browser dashboard may be used as developer test tools, but they are not the final Specter session.

The supplied desktop artwork establishes the visual direction: dark backgrounds, restrained gold lighting, mountain wallpaper, glass-like panels, an app dock, a status area, and matching lock/login and settings screens. The mockups are design references, not implementations. The [desktop mockup](../../Spectre%20OS%20Golden%20Glass%20Desktop.png), [lock-screen mockup](../../Spectre%20OS%20Golden%20Mountain%20Lock%20Screen.png), and [settings mockup](../../Spectre%20OS%20Golden%20Settings%20Dashboard.png) should become design and interaction specifications for the native apps.

### 6. Native system applications

First-party applications should use the shared Specter service contracts rather than each shelling out to unrelated desktop tools.

Initial vertical-slice applications:

- Specter Welcome and local account/session onboarding
- Specter Files, integrated with removable volumes and desktop portals
- Specter Terminal
- Specter Settings for displays, sound, network, Bluetooth, power, personalization, and accounts
- Specter App Center and update view
- Specter Notifications and a system status surface
- Specter CRM client, initially limited to accounts, contacts, deals, and tasks

The current GTK welcome and hub windows are useful first-party prototypes, not a finished desktop shell. The current HTML CRM is a web prototype and needs a native client before it is represented as a built-in native app.

### 7. Accounts, identity, and CRM

- **Machine identity:** local Linux users, authenticated by PAM. This allows sign-in and recovery even without internet.
- **Specter Account:** optional cloud identity for sync and cloud CRM. The current hosted identity integration is an application sign-in feature in progress; a Gmail, Yahoo, or other address is only an identity/login address. It does not create an inbox or a Specter-hosted mailbox.
- **CRM:** cloud data is scoped to the authenticated user with Supabase row-level security. The current SQL migrations and Python client are a foundation, not a finished native CRM product.
- **Email:** sending mail, receiving mail, account recovery mail, and providing @specter addresses require a separately operated mail service and delivery configuration. They are outside the current OS image.
- **Credential separation:** never store service-role keys in the image or desktop app; never persist a user's cloud password in local profile files. Supabase email-confirmation behavior is a project setting. Turning confirmation off can simplify development, but a public service needs a deliberate verification and recovery policy.

### 8. Applications and compatibility

Specter App Center is an original catalogue and policy layer over established package/runtime backends. It should show the source, permissions, runtime, update owner, and tested status for each app.

| App family | Planned integration | Product promise |
| --- | --- | --- |
| Linux | Debian packages first; Flatpak through portals for isolated desktop apps | Primary, supported ecosystem |
| Windows | Wine, and Proton where the app/games fit | Best effort, with per-app compatibility results; Wine translates Windows API calls and is not a universal Windows installation ([WineHQ](https://www.winehq.org/about)) |
| Android | Waydroid container integration after kernel and compositor support is proven | Optional experimental runtime; requires suitable Binder and ashmem/memfd kernel support, a Wayland session, and compatible APK architecture. Many APKs found online are ARM-only and do not work on x86-64 ([Waydroid requirements](https://docs.waydro.id/debugging/getting-essential-information), [APK guidance](https://docs.waydro.id/usage/install-and-run-android-applications)) |
| macOS | Darling may be evaluated as an optional experimental compatibility project | Not a general macOS desktop-app guarantee; maintain an application compatibility list ([Darling](https://www.darlinghq.org/), [Darling GUI limitations](https://docs.darlinghq.org/known-nonfunctional-software.html)) |
| iOS/iPadOS | No runtime in the initial product | Out of scope; do not advertise iOS app support |

Each compatibility report records app name/version, runtime version, hardware/GPU, installation source, launch result, major failures, and test date. Avoid presenting a single store category or icon as proof that an app will work.

### 9. Security, updates, and recovery

- Preserve Debian package signature verification. Publish Specter packages in an APT repository whose Release metadata is signed by a dedicated Specter archive key; keep signing keys away from ordinary CI runners. Debian's [SecureApt overview](https://wiki.debian.org/SecureApt) documents the signed Release-file trust chain.
- Package each Specter component as a versioned Debian package or metapackage. Keep the image build reproducible from pinned source revisions, package versions, and build inputs.
- Start with APT-based updates and clear recovery instructions. Do not invent an updater protocol before the package/signing/rollback requirements are met.
- Later, evaluate snapshot or A/B update designs with power-loss recovery and a tested rollback path.
- Use standard user permissions, PAM, PolicyKit, application portals, and runtime sandboxing. No blanket passwordless sudo and no root service that accepts arbitrary shell commands.
- Recovery tools should be available from a known bootable environment and must not silently erase user data.

### 10. Installer and release engineering

- Keep Debian live-build as the image assembler while making Specter's packages, boot configuration, installer flow, and release process the product.
- Build AMD64 images in Linux CI and locally in a Linux filesystem. Publish the ISO, checksum, package manifest, source revision, build logs, and hardware/VM release results together.
- The current build config sets Debian Installer to none. Although Calamares packages and branding files exist, installation is not considered supported until a clean install, boot, user creation, encryption policy, updates, and recovery are demonstrated.
- Use QEMU for every pull request that touches the boot path or base image. Keep a separate physical-hardware matrix for firmware, Wi-Fi, graphics, sleep/resume, audio, touchpads, external displays, and installer behavior.

## Repository boundaries

Keep the current Git repository as a monorepo while component contracts are changing. Package boundaries should be explicit before source repositories split.

- os/: Debian live-build configuration and image assembly; later, boot and install profiles.
- kernel/: source-reference, configuration, and package-build metadata for the separate Specter kernel repository.
- compositor/: Rust compositor prototype and protocol tests.
- shell/: Qt Quick shell and session clients.
- platform/: D-Bus APIs, system/user services, schemas, and policy.
- apps/: first-party applications, including the native CRM client.
- compat/: app-runtime adapters and compatibility reports.
- packaging/: Debian package definitions, repository metadata, signing and release tooling.
- supabase/: cloud-only database migrations and policies.
- specter-mobile/, specter-studio/, wall-street-edge/: optional product applications, not boot-critical OS components.

The repo currently uses older top-level names and mixes system prototypes with optional apps. Migrate code only after each target boundary has a defined owner and packaging contract; do not perform a cosmetic folder rename as a substitute for component architecture.

## Delivery sequence and exit criteria

### Phase 0 — architecture and source audit

Deliver this specification, the repository audit, a clean component map, and a list of boot/build blockers. Distinguish functioning code from visual or API prototypes.

### Phase 1 — bootable Debian base

Produce a small AMD64 live image with a Specter boot splash, normal Linux user security, a predictable local account path, networking, audio, and recovery shell. Gate: image boots in QEMU from UEFI and BIOS where supported; no stale session scripts or missing files stop image creation.

### Phase 2 — native login and compositor spike

Prototype the native Wayland compositor and login flow; compare Smithay and wlroots against the feature gate above. Gate: keyboard, pointer, windows, popups, panel surfaces, lock, XWayland, multiple outputs/scaling, and safe session exit work in the test matrix.

### Phase 3 — Specter shell vertical slice

Implement the panel, app launcher, workspace/task handling, notifications, wallpaper, lock handoff, and first-run experience. Gate: the system boots through a branded login into a Specter-controlled desktop without Chromium, Plasma, GNOME, or another desktop shell.

### Phase 4 — platform services and first-party apps

Implement service schemas and least-privilege D-Bus/PolicyKit boundaries; deliver Files, Terminal, Settings, App Center, and native CRM. Gate: each UI action uses the documented service contract, and denied privileged actions remain denied.

### Phase 5 — install, update, and recovery

Deliver an installable image, signed package repository, tested update path, recovery entry, and rollback plan. Gate: clean install and upgrade succeed on supported hardware and QEMU without data loss.

### Phase 6 — application compatibility

Integrate Flatpak first, then validate Wine and Waydroid on target hardware. Evaluate Darling separately and keep it experimental. Gate: every advertised app is backed by dated per-app results; unsupported app families are described honestly.

### Phase 7 — first public release

Publish the supported hardware list, installation guide, release artifacts, checksums, package manifest, source revision, known issues, support policy, and security update process.

## Current project status

The repository is an early developer image, not yet the target OS described above. Commit `f59686b` replaces the former KDE Plasma session with a Labwc Wayland compositor and a first-party GTK Layer Shell desktop, app launcher, Files, and Settings. GitHub Actions run [#10](https://github.com/hanler2026/specter-os/actions/runs/49500341780) successfully built and checksummed the image; the physical boot test is still pending. Labwc remains an interim compositor: Specter does not yet own the compositor, a complete system-service layer, signed package repositories, a validated installer, or recovery/release support.

The old Chromium desktop remains in the repository for web-app development, not as the desktop session. Some Specter account, CRM, store, and AI views still use web UI and are not yet first-party native applications. The Python gateway, cloud identity/CRM, mobile, trading, and studio modules each need to be judged by their actual implementation and validation status, not by the product mockups.

## References

- [Debian Live Manual: custom kernels and package integration](https://live-team.pages.debian.net/live-manual/html/live-manual/customizing-package-installation.en.html)
- [Smithay compositor building blocks](https://docs.rs/smithay/latest/smithay/)
- [Debian Trixie wlroots packages](https://packages.debian.org/search?keywords=wlroots&suite=trixie)
- [WineHQ: what Wine does](https://www.winehq.org/about)
- [Waydroid kernel requirements](https://docs.waydro.id/debugging/getting-essential-information)
- [Waydroid APK architecture guidance](https://docs.waydro.id/usage/install-and-run-android-applications)
- [Darling macOS translation layer](https://www.darlinghq.org/)
- [Darling known GUI limitations](https://docs.darlinghq.org/known-nonfunctional-software.html)
- [Debian SecureApt](https://wiki.debian.org/SecureApt)
