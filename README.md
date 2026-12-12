# Specter OS — v0.1 (Developer & Student Edition)

**Specter OS** is a lightweight, hybrid Linux-based operating system designed to feel familiar to both **macOS** and **Windows** users with a **Liquid Glass** GNOME Wayland desktop, built-in **Universal App Compatibility** (Linux, Android APKs, Windows `.exe`/`.msi`), and an optional, user-controlled **Specter AI** engine (local uncensored/open-weight models + Bring Your Own API Key + instant master **ON/OFF** switch).

---

## Key Features (v0.1 Developer Edition)

- **Boot Anywhere**:
  - **Live USB / External Drive**: Flash `specter-os-0.1.0-dev-amd64.iso` to a USB drive (Rufus, Ventoy, balenaEtcher) and boot directly without touching your PC.
  - **Dual-Boot with Windows**: Built-in **Calamares** installer with GRUB `os-prober` lets you install Specter OS side-by-side with Windows.
  - **Standalone Install**: Wipe a drive and run Specter OS as your full-time daily driver.
- **Liquid Glass GNOME Wayland Desktop**:
  - Floating macOS-style frosted glass dock (`Dash to Dock` + `Blur My Shell`)
  - Familiar Windows-style app launcher (`ArcMenu`) & system tray
  - Sleek dark translucent Specter Glass theme
- **Specter Bridge (Universal App Compatibility)**:
  - **Linux**: Native APT packages, Flatpak (Flathub pre-configured), and `.AppImage`
  - **Android (`.apk`, e.g., WhatsApp)**: Pre-configured **Waydroid** container on Wayland (`specter-app install app.apk` or double-click `.apk`)
  - **Windows (`.exe` / `.msi`)**: Pre-configured **Wine** + isolated Specter prefix (`specter-app install setup.exe` or double-click `.exe`)
  - **Web / PWA**: Instant standalone web-app wrappers for services like WhatsApp Web, Figma, etc.
- **Specter AI (Optional, Uncensored-Ready, Master ON/OFF)**:
  - **Master Toggle**: Turn AI completely **OFF** (stops local daemon, blocks AI calls, zero background resource usage), or set to **LOCAL**, **CLOUD (BYOK)**, or **HYBRID**.
  - **Local Models**: Powered by **Ollama** — pull and run any open-weight or uncensored GGUF model (e.g., `dolphin-mistral`, `qwen2.5-coder`, `deepseek-r1`, `llama3.2`).
  - **BYOK (Bring Your Own Key)**: Plug in your API keys for OpenAI, Google Gemini, Anthropic, OpenRouter, or any OpenAI-compatible endpoint.
  - **Control Center + CLI**: Manage everything from the **Specter Control Center** GUI or `specter-ai` CLI.
- **Developer & Student Ready**:
  - Pre-installed: Git, Python 3, Node.js, GCC/G++, CMake, Neovim, tmux, Podman, curl, jq, ripgrep, fzf.

---

## Repository Structure

```text
Specter OS/
├── specter-ai/          # Specter AI local gateway, master ON/OFF switch, BYOK & Ollama router, CLI
├── specter-bridge/      # Universal app runner (.apk via Waydroid, .exe via Wine, .AppImage, PWA)
├── specter-ui/          # Liquid Glass Specter Control Center & AI Workspace GUI
├── os/                  # Debian live-build ISO configuration, GNOME Liquid Glass theme, Calamares
├── scripts/             # Windows/Linux build & preview helpers
├── Dockerfile.builder   # Containerized Linux ISO builder
└── .github/workflows/   # Automated Cloud ISO build via GitHub Actions
```

---

## Quick Start

### 1. Preview Specter Control Center & Specter AI Right Now (Windows / Linux / macOS)
You can launch the Specter AI Gateway and Liquid Glass Control Center locally on your current machine:

```powershell
python .\specter-ui\launch_preview.py
```

### 2. Build the Bootable `.iso` File

Because assembling a bootable Linux `.iso` requires Linux kernel tools (`live-build`, `squashfs-tools`, `xorriso`), you have **three easy ways** to generate `dist/specter-os-0.1.0-dev-amd64.iso`:

1. **Cloud Build via GitHub Actions (No Linux/WSL needed on your PC)**:
   Push this repo to GitHub -> go to **Actions -> Build Specter OS ISO -> Run workflow** -> download the finished `.iso` artifact.
2. **Local Build on Windows via WSL2 or Docker Desktop**:
   ```powershell
   .\scripts\build-windows.ps1
   ```
3. **Direct Build on any Debian/Ubuntu Linux machine**:
   ```bash
   sudo ./os/build.sh
   ```

### 3. Flash to a Bootable USB Drive
1. Download [Rufus](https://rufus.ie/) or [Ventoy](https://www.ventoy.net/).
2. Select `dist/specter-os-0.1.0-dev-amd64.iso` and flash it to an 8 GB+ USB drive.
3. Reboot, open your BIOS/UEFI Boot Menu (`F12`, `F2`, `Esc`, or `Del`), and boot from the USB drive.
4. Choose **Try Specter OS** (live USB) or click **Install Specter OS** on the desktop to dual-boot alongside Windows or install standalone.

---

## Roadmap
- **v0.1 (Current — Developer & Student Edition)**: Bootable live/installable ISO, Liquid Glass GNOME Wayland, Waydroid + Wine bridge, Specter AI (Local + BYOK + Master ON/OFF), core dev toolchain.
- **v0.2 (Developer Polish)**: System-wide hotkey AI overlay (`Super + Space`), local RAG file indexing, one-click dev environment templates.
- **v1.0 (General Public Edition)**: Simplified graphical Specter App Store, automatic GPU/Wi-Fi driver wizard, zero-CLI setup.
