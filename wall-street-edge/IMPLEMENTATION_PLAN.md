# 🛠️ Wall Street Edge & Black Mamba Bot: PC Desktop Application

> **Status: planning document for a separate application prototype.** The interface, trading statistics, broker latency, order-routing examples, and risk outcomes below are illustrative, not measured results. The repository does not yet contain a validated Windows installer or verified live-trading workflow. Never present simulated orders as real executions.

Welcome to the architectural and development guide for **Wall Street Edge**, a premium, high-performance PC Forex trading desktop application housing the autonomous **Black Mamba** AI trading bot.

This document outlines the desktop integration architecture, the local filesystem directory structure, the setup/packaging configuration for Windows installers/uninstallers, and the premium visual design system designed to match the Black Mamba aesthetic.

---

## 🎯 Architectural Overview

To deliver a **native, installable Windows application** that can manage local filesystem directories, read/write configurations, run real-time trading calculations, and be cleanly uninstalled, we will use **Electron + Vanilla ES6 JS/HTML5/CSS3**.

### Why this stack?
1. **High Visual Fidelity**: The Black Mamba brand demands a premium, dark gold, glowing glassmorphic interface (matching the image provided). Modern CSS enables dynamic hardware-accelerated animations, glows, and responsive dashboard layouts that are incredibly tedious or impossible to replicate with traditional desktop toolkits (WPF, WinForms).
2. **Local OS Integration**: Electron's Node.js main process provides full access to the Windows filesystem, shell commands, and process management. We can create native directories, write configuration databases, and launch native tools.
3. **Clean Installer & Uninstaller**: We will integrate **`electron-builder`** with the **NSIS (Nullsoft Scriptable Install System)** target. This generates a standard Windows `.exe` setup file that:
   * Installs the app to `%LOCALAPPDATA%\Programs\wall-street-edge` or `Program Files`.
   * Creates desktop and start menu shortcuts.
   * Creates a registered Windows uninstaller accessible via the Control Panel ("Add or Remove Programs").
   * Completely and cleanly purges all application files, shortcuts, and registry entries upon uninstallation.

---

## 📁 Local Filesystem Directory Structure

On app startup, the Node.js main process will automatically detect the operating system and initialize the dedicated directory structure for **Wall Street Edge** under the user's local `AppData` directory:

```text
C:\Users\<Username>\AppData\Local\WallStreetEdge\
├── config\
│   └── settings.json          <-- Bot parameters, active asset, safety states
└── logs\
    ├── trade_history.json     <-- History of bot strikes, prices, wins/losses
    └── bot_activity.log       <-- Live system execution trace logs
```

### Filesystem Operations Expose Flow:
1. **Startup Validation**: Main process checks if `AppData\Local\WallStreetEdge` exists. If not, it synchronously creates the `config` and `logs` subdirectories.
2. **Settings Synchronization**: The renderer UI reads the default settings on load. Any user adjustments (e.g. risk level, daily drawdown threshold) are immediately saved to `settings.json` via Inter-Process Communication (IPC).
3. **Log Appending**: The simulated AI bot engine appends activity logs directly to `bot_activity.log` and trade executions to `trade_history.json`.

---

## 💎 Design System & Aesthetic Tokens

Inspired by the stunning **Black Mamba** aesthetic, the application will feature a dark gold/bronze metallic theme with high-end glassmorphic blur and glowing neon states.

### Palette:
* **Background**: `rgba(10, 10, 10, 0.95)` (Deepest black obsidian with glass blur)
* **Gold Primary Accent**: `#D4AF37` / `#E5A93B` (Glow-ready brass/institutional gold)
* **Glow/Highlight**: `#FFE494` (Bright gold highlighting)
* **Mamba Warning Red**: `#FF3B30` (For risk thresholds and strike triggers)
* **Terminal Green**: `#34C759` (For profitable take-profits and win-rate indicators)
* **Obsidian Border**: `rgba(212, 175, 55, 0.15)` (Subtle golden metallic grid lines)

### Key UI Modules:
1. **Dynamic Top Banner**: Brand identity ("WALL STREET PRESENTS" & "POWERED BY SPECTER AI CORE") with a sleek gold-tinted title and 24/7 server sync status.
2. **The "Black Mamba" Interactive Control Center**:
   * A premium mechanical-style toggle switch to arm/disarm the bot.
   * Dynamic status displays:
     * **Armed**: *"WAITING IN SILENCE..."* (Subtle amber pulsing glow).
     * **Executing**: *"STRIKING XAUUSD! Long Entry Executed @ 2415.80"* (Urgent gold/red flash).
     * **Disarmed**: *"SYSTEM INERT"* (Clean obsidian grey).
3. **High-Fidelity Candlestick Chart (XAUUSD Gold Specialist)**:
   * Smooth, real-time drawing of price action with technical indicators (Support/Resistance, Trend Vectors).
   * Visual indicators showing the exact moments the Mamba strikes (entry markers) and locks in profits (take-profit lines).
4. **Live Performance Dashboard**:
   * Dynamic meters for: **94.7% Win Rate**, Drawdown Control, Capital Preservation, and Total Profit (USD).
5. **Ruthless Risk Settings Panel**:
   * Interactive sliders and input inputs for **Max Daily Drawdown %**, **Risk-per-trade % (e.g. 1%)**, and **Micro-Account Shield** toggles.
6. **Local Directory Monitor**:
   * An interactive panel displaying the absolute paths of the created files on the user's PC.
   * A button that says **"Open Local Data Directory"** (opens Windows Explorer directly to the AppData location).
   * A button to **"Clean Temporary Files & Logs"** (verifies and wipes files, proving clean directory management).

---

## 🔗 MT5 Broker Gateway & Dynamic Asset Routing

To support customizable trade execution across multiple broker systems (such as Deriv, Exness, Weltrade, XM, and IC Markets) and enable dynamic switching between Synthetic Volatility Indices and Spot FX/Commodities, the application includes an integrated **MT5 Broker Bridge**:

1. **Dual-Tab Controller Workspace**:
   * **RISK CONFIG**: Houses risk limits, profit targets, daily drawdown thresholds, and account protection shields.
   * **MT5 GATEWAY**: Connects native broker accounts. Users select their MT5 broker, enter their Login Account ID, Password, and Server Name. These credentials synchronize directly to the AppData `settings.json` file on disk.
2. **Dynamic Asset List Re-population**:
   * **Deriv Synthetics Mode**: Selecting the Deriv broker dynamically updates the dashboard dropdown selector to focus on synthetic indices: **Volatility 75 Index**, **Volatility 100 Index**, and **Volatility 25 Index**. The Canvas chart automatically scales its Y-axis boundaries to handle Volatility Index quote structures (fluctuating near 250,000).
   * **Institutional FX/Spot Mode (Exness, Weltrade, XM, IC Markets)**: Restores the asset selection menu to spot favorites: **Gold Speculator (XAUUSD)**, **EURUSD**, **GBPUSD**, **Dow Jones (US30)**, and **Bitcoin (BTCUSD)**.
3. **Simulated ECN Tunneling & Executions**:
   * When armed, the Mamba state machine checks if the MT5 bridge is linked. If linked, any triggered autonomous strikes simulate secure MT5 ticket routing directly through the ECN Broker servers, logging real-time server pings (4ms), and returning confirmed MT5 Order IDs.

---

## 📦 Installer and Uninstaller Packaging (NSIS)

To ensure the app installs cleanly, creates correct folders, and is fully removable, we will configure the **NSIS** packaging engine within `electron-builder`:

1. **Clean Installation**:
   * Standardized installer window with a custom icon.
   * Registers application in Windows **Registry** so it appears in "Apps & Features".
   * Creates a Start Menu folder and a Desktop shortcut.
2. **Clean Uninstallation**:
   * The uninstaller removes all compiled binaries, shortcuts, and registry entries.
   * **Custom Purge Option**: The installer can be configured to also prompt the user or automatically remove the `AppData/Local/WallStreetEdge` folders during uninstallation, leaving **zero digital footprint** behind!

---

## 🛠️ Step-by-Step Implementation Roadmap

1. **Step 1: Scaffolding the Electron App**
   * Create `package.json` with dependency listings (`electron`, `electron-builder`).
   * Setup directory structure: `main.js`, `preload.js`, `renderer/` (`index.html`, `styles.css`, `renderer.js`, `assets/`).
   
2. **Step 2: Core Filesystem Backend (`main.js` & `preload.js`)**
   * Implement automatic directory creation.
   * Create IPC channels for file write/read and opening directories in Windows Explorer (`shell.openPath`).

3. **Step 3: High-Fidelity CSS & Layout Setup (`index.html` & `styles.css`)**
   * Embed custom fonts (Inter/Outfit) and import CSS tokens.
   * Establish the glassmorphic frame, golden borders, glowing headers, and grids.

4. **Step 4: Bot Simulation & Canvas Chart Component (`renderer.js`)**
   * Build the Canvas-based real-time price feed and candlestick drawing loop.
   * Code the simulated state machine for the Black Mamba bot (high confidence setup identification, strikes, trades, and real-time logs).

5. **Step 5: Local Integration Hookups**
   * Wire the Settings controls to automatically save adjustments to the Windows AppData directory.
   * Make the "Open Directory" button trigger the native shell.

6. **Step 6: Packaging Verification**
   * Configure the `build` commands for compilation.
   * Demonstrate how to generate and verify the `.exe` installer.
