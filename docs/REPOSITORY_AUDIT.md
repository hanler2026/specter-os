# Repository audit

This is an engineering audit of the repository as it exists alongside the Specter OS architecture specification. It separates source code, design references, and unimplemented claims so the team can build toward a real native desktop without treating mockups as working features.

## Scope

- Inventoried the project tree while excluding Git internals, Gradle caches, generated build directories, node modules, and image outputs.
- Reviewed the boot/package configuration, build scripts, Docker and GitHub Actions configuration, native and web UI entry points, local gateway and OS-control code, Supabase migrations, application/runtime prototypes, and the supplied visual assets.
- Did not print or copy the ignored Supabase credentials file. The build staging rules exclude it; public project configuration remains in the intended image path.
- This is a source/configuration inspection. The source verification checks pass, but the ISO was not built or booted in this Windows environment.

The inventory contained 147 regular files in scope, of which 133 were Git-tracked at the time of inspection. The remaining files include user-provided design images and local build/source additions. Generated caches and private credential values are excluded from this count and from the image build context.

## Major findings

### Boot and desktop

1. The build manifest selects KDE Plasma Wayland with LightDM, and the Specter session wrapper executes startplasma-wayland. That provides a native Linux desktop but does not provide a Specter-owned compositor or shell.
2. The README described the older labwc + Chromium shell and no longer matched the current package list; it now describes the current Plasma prototype and links the architecture/audit documents.
3. The initial audit found an old login-profile script that started labwc on TTY1 plus labwc skeleton configuration even though the current package manifest uses Plasma. Both were removed from the active image configuration.
4. Before this audit, the configure hook attempted to chmod a deleted specter-session-init script and a native CRM file that does not exist. With set -e, those missing chmod operands could stop live-build. These missing-file references are now removed.
5. The native hub is a GTK launcher window, not a desktop shell. It previously listed a nonexistent native CRM command; it now labels and opens the existing browser CRM as a prototype.
6. The gateway previously had no current user service to start it. A systemd user unit and global enablement are now present; the hub and welcome windows remain normal apps and are not forced open as the desktop session.
7. The build previously combined Debian Live's `noautologin` option with a LightDM config that cleared the autologin user, causing a manual login prompt during the preview. The preview now autologs into the temporary `specter` user; `specter`/`live` remains the fallback Debian Live credential and must not become an installed user's password.
8. The live-build command sets debian-installer to none. Stale Calamares branding is removed from the image overlay; there is no supported installer until a clean install is implemented and demonstrated. The build script labels its output a live ISO prototype.

### OS integration and security

1. Wallpaper changes and session locking now use Plasma and logind interfaces. Touchpad and desktop-icon controls report that they are not implemented instead of writing labwc settings or invoking GNOME extensions. Remaining controls still need compositor-neutral service contracts before they can become product APIs.
2. The desktop HTTP gateway is useful for prototyping cloud/account and CRM features. It should not become the privileged system-control API; the target is typed D-Bus services with narrowly scoped PolicyKit authorization.
3. Supabase account and CRM components are separate from local PAM login. The app uses a public project key; service-role credentials must remain outside the OS image and client code.
4. There is no Specter mail server or mailbox service. A user's external email address can be a sign-in identifier, but this does not create a Specter inbox.
5. The source contained Windows, Android, and Apple compatibility labels that overstated what the runtimes can do. The UI and runtime status now separate web apps from macOS apps and mark Android/macOS experimental; iOS support is not claimed.
6. The Android WebView wrapper previously granted all requested site permissions, allowed universal file-URL access, and permitted cleartext traffic. The wrapper now blocks navigation away from bundled content, denies embedded web permissions, disables universal file access and cleartext traffic, and displays a notice that remote control is not implemented.

### Build and release

1. Docker and WSL helpers stage builds in a Linux filesystem and exclude the secret-details file, which is correct for live-build permission and symlink needs.
2. The GitHub Actions workflow previously built an Android APK inside the OS ISO job and continued on failure. It is now a separate workflow, so Android packaging no longer mutates the OS build.
3. The image hooks previously installed Waydroid, Ollama, and OpenCode using live network downloads, including an unpinned root installer. The Waydroid/Ollama install hooks are removed and the OpenCode download is removed; these optional runtimes need versioned packages and a separate install flow. The optional tools hook now uses Trixie's `bind9-dnsutils` package and no longer tries to install `scrcpy` from backports that are not enabled.
4. The Wine32 hook referenced the pre-Trixie `libgnutls30` package name, which Trixie replaced with `libgnutls30t64`. Those unnecessary explicit dependencies were removed so Wine32 uses its declared dependency graph; failure to add the optional 32-bit runtime remains non-fatal to the preview image.
5. The current image includes broad developer/runtime packages by default. Split the eventual image into core boot/desktop packages and optional feature bundles.
6. Version 0.4.0-dev is canonical in VERSION, but branding and older documents still contain 0.2/0.3 values and use both Specter and Spectre spellings. Release metadata and visible product naming need one source of truth.
7. The Wall Street Edge installer script was hard-coded to a different developer's Windows path, required elevation, stopped every Node/Electron process, and cleared the global Electron cache. The app's package manifest also has no build scripts, pinned dependencies, or lockfile. The script is now non-destructive and reports that packaging is not ready; its installation guide no longer claims an installer exists.

### Product modules

| Area | Current contents | Product classification |
| --- | --- | --- |
| os/ | live-build files, branding, package list, hooks, startup remnants | image/bootstrap prototype; needs the custom desktop and install/recovery milestones |
| specter-ui/native/ | GTK welcome and app hub | native app prototypes, not a shell or full settings system |
| specter-ui/web/ | setup, desktop, store, account, and CRM screens | UI prototypes; desktop HTML is not the target OS shell |
| specter-ai/ | gateway, accounts, CRM, store, AI, system controls, trading and integrations | mixed cloud/local prototypes; split privileged OS APIs from optional product features |
| supabase/ | profile and CRM SQL migrations | cloud schema foundation; requires deployment and policy validation in the user's Supabase project |
| specter-bridge/ | app bridge prototype | compatibility launcher, not a universal runtime |
| specter-mobile/ | companion mobile source and Android project | optional UI prototype; remote requests are disabled until authenticated pairing is implemented |
| specter-studio/ | developer-agent configuration and setup | optional developer product; not a boot-critical OS dependency |
| wall-street-edge/ | trading UI and MT5-related Python source plus promotional implementation documents | separate product prototype; installation and trading claims require their own source-backed validation |
| root PNG/JPG/SVG assets | logo, wallpaper, desktop, lock, settings, store, and setup references | visual design direction; retain and convert into first-party system assets as needed |

## Corrections made with this audit

- Added the architecture specification at docs/architecture/SPECTER_OS_ARCHITECTURE.md.
- Replaced the stale README architecture and boot instructions with the actual current state and the target roadmap.
- Removed missing-file references from the live-build configure hook, added a systemd user service for the local gateway, and changed the hub's CRM entry to identify the browser prototype honestly.
- Removed Android APK compilation from the ISO workflow and added a separate mobile build workflow; removed the two unpinned runtime installer hooks and the OpenCode latest-release download from image construction.
- Corrected app-compatibility status text and Android runtime claims; tightened the mobile WebView's file, navigation, and permission behavior, and labelled remote control as a prototype.
- Replaced the Wall Street Edge installer helper's global process/cache deletion with local prerequisite checks and corrected the trading project's installation documentation.
- Removed the obsolete labwc TTY autostart path from the active image configuration; it conflicts with the current LightDM/Plasma session.
- Removed the contradictory no-autologin settings from the live-preview boot path; LightDM now starts the temporary Specter session automatically while the image remains live-only.
- Removed the unvalidated Calamares installer package and launcher from the live image, so the current USB image is explicitly preview-only.
- Removed stale Calamares branding files from the image overlay so an unimplemented installer is not shipped as if ready.
- Removed the inactive GNOME Shell/dconf dock configuration and unused GNOME theme from the Plasma prototype image, along with the Chromium-backed Control Center launcher; retained the browser UI as an explicitly labelled app prototype.
- Removed an overly broad PolicyKit rule that silently granted every NetworkManager and logind action to the live user; ordinary Debian PolicyKit authorization now governs those requests.
- Made bundled wallpaper changes apply through Plasma and screen locking use logind; unsupported touchpad and desktop-icon controls now return clear unsupported results rather than changing unrelated desktop configuration.
- Corrected the optional Wine32 package selection for Debian Trixie and declared the Bluetooth firmware package in the image manifest.
- Removed the obsolete `plasma-workspace-wayland` package name; Debian Trixie supplies the Wayland session in `plasma-workspace`. Checked the image, builder, and hook package names against current Debian Trixie package indexes and added that check to GitHub Actions before the full ISO build.
- Marked the current image and GitHub Actions artifact as native-desktop prototypes rather than claiming they already implement the original Specter desktop.

## Remaining engineering work

1. Finish splitting remaining optional features out of the base ISO and pin package versions for release builds.
2. Implement the Specter compositor and shell feature spike; remove KDE from the release session only after the Specter session owns the desktop path.
3. Complete the remaining touchpad, desktop-icon, and hardware controls through compositor-neutral service contracts.
4. Define and package a stable gateway/service startup model; add the native CRM client or label the existing web app as a prototype.
5. Build and boot the image in Linux CI/QEMU. Repair all Debian package and hook failures against the actual Trixie archive.
6. Demonstrate a clean install, account creation, updates, recovery, and supported hardware before calling the image installable or daily-driver ready.
7. Maintain per-app compatibility results for Linux, Windows, Android, and any experimental macOS runtime.

## Audit limits

The repository's Python and Node source checks passed in the local environment. The Windows build helper can use Docker Desktop or WSL2, but neither build backend is installed here, and this machine has no Linux build environment. No ISO build, boot, installer, hardware support, Android APK build, app-compatibility result, or Supabase deployment is represented as verified. GitHub Actions is configured to run the source checks and produce the preview ISO when the changes are pushed and the workflow is run.
