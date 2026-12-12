# 📦 Wall Street Edge – Installation Guide

## ✅ Is the app installable?
Yes. The application is built with **Electron** and packaged using **electron‑builder** with the **NSIS** target. This generates a standard Windows ```.exe``` installer that:
- Installs the app to the user’s `%LOCALAPPDATA%\\Programs\\WallStreetEdge` (or `Program Files` if elevated).
- Creates Start‑Menu and Desktop shortcuts.
- Registers an entry in **Add or Remove Programs** so the user can uninstall cleanly.
- Optionally purges the hidden `AppData\\Local\\WallStreetEdge` data folder during uninstall.

---

## 🛠️ Prerequisites (developer side)
| Requirement | Reason |
|------------|--------|
| **Node.js ≥ 20.x** (download from nodejs.org) | Provides the runtime for Electron and npm scripts. |
| **Git** (optional) | To clone the repository if needed. |
| **Python 3.10+** (for optional MT5 bridge) | Required only if you compile the Python bridge. |
| **Visual C++ Build Tools** (Windows) | Needed for native Node modules during `npm install`. |

Make sure `node` and `npm` are available in your `PATH`:
```bash
node -v
npm -v
```

---

## 📂 Project Setup (one‑time)
```bash
# 1️⃣ Clone the repo (if not already present)
git clone https://github.com/your-org/wall-street-edge.git
cd wall-street-edge

# 2️⃣ Install dependencies
npm ci   # installs exact versions from package-lock.json
```
> **Tip:** The `npm ci` command is deterministic and ensures the same dependency graph across machines, keeping the build reproducible.

---

## ⚙️ Build & Package the Installer
1. **Run the build script** – this compiles the Electron source and bundles it.
```bash
npm run build   # typically runs electron-builder with the "package" target
```
2. **Create the Windows installer** – the same command also produces an NSIS ```.exe``` file located in `dist/`.
   - The generated installer is named something like `WallStreetEdge-Setup-1.0.0.exe`.
   - You can customize the installer icon, licence text, and the optional purge step in `electron-builder.yml` (see the `nsis` section).

---

## 📥 End‑user Installation Steps
1. **Download the installer** – provide the `.exe` file on your website, a private S3 bucket, or a release page.
2. **Run the installer** – double‑click the file. Windows will prompt for elevation if installing to `Program Files`.
3. **Follow the wizard** – the UI follows the premium Black Mamba theme (glass‑morphic background with gold accents). Choose the install location (default is recommended).
4. **Finish** – after installation you’ll see a shortcut on the Desktop and in the Start‑Menu.
5. **First launch** – the app will automatically create its configuration folder under:
   ```
   %LOCALAPPDATA%\\WallStreetEdge\\
   ```
   This holds `settings.json`, logs, and trade history.

---

## 🧹 Clean Uninstallation
- Open **Add or Remove Programs** (or the shortcut created by the installer) and click **Uninstall**.
- The uninstaller removes the program files, shortcuts, registry entries, and—if you enabled the *Custom Purge Option*—the hidden `AppData\\Local\\WallStreetEdge` folder, leaving no trace.

---

## 📑 Quick Reference Commands
| Action | Command |
|--------|---------|
| Build & package installer | `npm run build` |
| Run app in dev mode | `npm start` |
| Clean generated files | `npm run clean` (you may add this script) |

---

**Enjoy a seamless, premium trading experience with Wall Street Edge!**
