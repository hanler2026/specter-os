const { app, BrowserWindow, ipcMain, shell, safeStorage } = require('electron');
const path = require('path');
const fs = require('fs');
const { spawn } = require('child_process');
const { analyzeCandles } = require('./brain/market_brain');

// Initialize local app directories in AppData\Local\WallStreetEdge
const userAppDataPath = app.getPath('userData'); // typically AppData\Roaming, let's use Local or AppData
const appDirRoot = path.join(app.getPath('appData'), '..', 'Local', 'WallStreetEdge');
const configDir = path.join(appDirRoot, 'config');
const logsDir = path.join(appDirRoot, 'logs');

const settingsPath = path.join(configDir, 'settings.json');
const tradeHistoryPath = path.join(logsDir, 'trade_history.json');
const activityLogPath = path.join(logsDir, 'bot_activity.log');

// Ensure directories exist
function ensureDirectories() {
  if (!fs.existsSync(appDirRoot)) fs.mkdirSync(appDirRoot, { recursive: true });
  if (!fs.existsSync(configDir)) fs.mkdirSync(configDir, { recursive: true });
  if (!fs.existsSync(logsDir)) fs.mkdirSync(logsDir, { recursive: true });
}

// Default settings object
const defaultSettings = {
  armed: false,
  activeAsset: "XAUUSD",
  riskPerTrade: 1.0,
  maxDailyDrawdown: 5.0,
  microShield: true,
  trailingStop: true,
  profitTarget: 1000.0,
  confidenceFilter: 90,
  profileName: "Trader",
  sounds: true,
  savedSymbols: {},
  customSymbols: [],
  closeAtProfitTarget: null,
  mt5Broker: "Deriv",
  mt5Login: "",
  mt5Server: "",
  mt5PasswordEncrypted: "",
  mt5Linked: false
};

// Default trade history (empty array)
const defaultTrades = [];

let mainWindow;
let splashWindow;

function createWindow() {
  ensureDirectories();

  splashWindow = new BrowserWindow({
    width: 1100,
    height: 620,
    frame: false,
    resizable: false,
    alwaysOnTop: true,
    show: true,
    icon: path.join(__dirname, 'renderer', 'assets', 'icon.png')
  });
  splashWindow.loadFile(path.join(__dirname, 'renderer', 'splash.html'));
  
  mainWindow = new BrowserWindow({
    width: 1300,
    height: 850,
    minWidth: 1024,
    minHeight: 768,
    frame: true, // Keep standard title bar for stability and standard desktop look
    icon: path.join(__dirname, 'renderer', 'assets', 'icon.png'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false
    },
    show: false
  });

  // Load index.html
  mainWindow.loadFile(path.join(__dirname, 'renderer', 'index.html'));

  mainWindow.once('ready-to-show', () => {
    setTimeout(() => {
      if (splashWindow && !splashWindow.isDestroyed()) splashWindow.close();
      mainWindow.show();
    }, 2200);
  });

  // Open the DevTools during development if needed (can be toggled in UI)
  // mainWindow.webContents.openDevTools();

  mainWindow.on('closed', () => {
    mainWindow = null;
  });
}

app.on('ready', createWindow);

// Window control IPC (minimize, close, hide to tray)
const { Menu, Tray, nativeImage } = require('electron');
let appTray = null;

ipcMain.on('window-control', (event, action) => {
  if (!mainWindow) return;
  switch (action) {
    case 'minimize':
      mainWindow.minimize();
      break;
    case 'close':
      // Hide to tray instead of quitting
      mainWindow.hide();
      if (!appTray) {
        const trayIcon = nativeImage.createFromPath(path.join(__dirname, 'renderer', 'assets', 'icon.png'));
        appTray = new Tray(trayIcon);
        const contextMenu = Menu.buildFromTemplate([
          { label: 'Show Wall Street Edge', click: () => mainWindow.show() },
          { label: 'Quit', click: () => app.quit() }
        ]);
        appTray.setToolTip('Wall Street Edge (running in background)');
        appTray.setContextMenu(contextMenu);
        appTray.on('click', () => mainWindow.show());
      }
      break;
    case 'restore':
      mainWindow.show();
      break;
  }
});

ipcMain.on('quit-app', () => {
  app.quit();
});

ipcMain.on('minimize-to-tray', () => {
  if (mainWindow) {
    mainWindow.hide();
    if (!appTray) {
      const trayIcon = nativeImage.createFromPath(path.join(__dirname, 'renderer', 'assets', 'icon.png'));
      appTray = new Tray(trayIcon);
      const contextMenu = Menu.buildFromTemplate([
        { label: 'Show Wall Street Edge', click: () => mainWindow.show() },
        { label: 'Quit', click: () => app.quit() }
      ]);
      appTray.setToolTip('Wall Street Edge (running in background)');
      appTray.setContextMenu(contextMenu);
      appTray.on('click', () => mainWindow.show());
    }
  }
});

// Ensure the app quits when all windows are closed (except on macOS) – unchanged behavior
app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') {
    app.quit();
  }
});

app.on('activate', () => {
  if (mainWindow === null) {
    createWindow();
  }
});

// IPC Handler: Get Absolute Local Paths
ipcMain.handle('get-paths', () => {
  ensureDirectories();
  return {
    root: appDirRoot,
    config: settingsPath,
    trades: tradeHistoryPath,
    logs: activityLogPath
  };
});

// IPC Handler: Load Configuration settings.json
ipcMain.handle('load-config', () => {
  ensureDirectories();
  try {
    if (fs.existsSync(settingsPath)) {
      const data = fs.readFileSync(settingsPath, 'utf8');
      const config = JSON.parse(data);
      if (config.mt5PasswordEncrypted && safeStorage.isEncryptionAvailable()) {
        try {
          config.mt5Password = safeStorage.decryptString(Buffer.from(config.mt5PasswordEncrypted, 'base64'));
        } catch (err) {
          config.mt5Password = "";
        }
      }
      return config;
    } else {
      fs.writeFileSync(settingsPath, JSON.stringify(defaultSettings, null, 2), 'utf8');
      return defaultSettings;
    }
  } catch (err) {
    console.error("Error reading config", err);
    return defaultSettings;
  }
});

// IPC Handler: Save Configuration settings.json
ipcMain.handle('save-config', (event, newConfig) => {
  ensureDirectories();
  try {
    const safeConfig = {
      ...defaultSettings,
      ...newConfig,
      mt5Linked: false
    };
    if (newConfig?.mt5Password && safeStorage.isEncryptionAvailable()) {
      safeConfig.mt5PasswordEncrypted = safeStorage.encryptString(newConfig.mt5Password).toString('base64');
    }
    delete safeConfig.mt5Password;
    fs.writeFileSync(settingsPath, JSON.stringify(safeConfig, null, 2), 'utf8');
    return { success: true };
  } catch (err) {
    console.error("Error saving config", err);
    return { success: false, error: err.message };
  }
});

function runMt5Bridge(payload, timeoutMs = 15000) {
  return new Promise((resolve) => {
    const bridgePath = path.join(__dirname, 'mt5_bridge.py');
    const pythonCommand = process.platform === 'win32' ? 'py' : 'python3';
    const pythonArgs = process.platform === 'win32' ? ['-3', bridgePath] : [bridgePath];
    const child = spawn(pythonCommand, pythonArgs, {
      stdio: ['pipe', 'pipe', 'pipe'],
      windowsHide: true
    });

    let stdout = '';
    let stderr = '';
    const timer = setTimeout(() => {
      child.kill();
      resolve({ status: 'error', message: 'MT5 bridge timed out. Confirm MetaTrader 5 is installed, logged in, and reachable.' });
    }, timeoutMs);

    child.stdout.on('data', (chunk) => {
      stdout += chunk.toString();
    });
    child.stderr.on('data', (chunk) => {
      stderr += chunk.toString();
    });
    child.on('error', (err) => {
      clearTimeout(timer);
      resolve({ status: 'error', message: `Unable to start Python MT5 bridge: ${err.message}` });
    });
    child.on('close', () => {
      clearTimeout(timer);
      try {
        resolve(JSON.parse(stdout));
      } catch (err) {
        resolve({ status: 'error', message: stderr || stdout || err.message });
      }
    });

    child.stdin.write(JSON.stringify(payload));
    child.stdin.end();
  });
}

ipcMain.handle('analyze-market', (event, payload) => {
  try {
    return { success: true, analysis: analyzeCandles(payload || {}) };
  } catch (err) {
    return { success: false, error: err.message };
  }
});

ipcMain.handle('mt5-test-connection', async (event, credentials) => {
  ensureDirectories();
  const result = await runMt5Bridge({ action: 'connection_test', credentials });
  if (result.status === 'success') {
    fs.appendFileSync(activityLogPath, `[${new Date().toISOString()}] MT5 connection verified for account ${credentials.login}\n`, 'utf8');
  }
  return result;
});

ipcMain.handle('mt5-execute-trade', async (event, payload) => {
  ensureDirectories();
  const result = await runMt5Bridge({ action: 'order', ...payload }, 20000);
  fs.appendFileSync(activityLogPath, `[${new Date().toISOString()}] MT5 order result: ${JSON.stringify(result)}\n`, 'utf8');
  return result;
});

ipcMain.handle('mt5-action', async (event, payload) => {
  ensureDirectories();
  const action = payload?.action || 'account_info';
  const result = await runMt5Bridge(payload, 20000);
  fs.appendFileSync(activityLogPath, `[${new Date().toISOString()}] MT5 ${action} result: ${JSON.stringify(result)}\n`, 'utf8');
  return result;
});

// IPC Handler: Load Trade History
ipcMain.handle('load-trades', () => {
  ensureDirectories();
  try {
    if (fs.existsSync(tradeHistoryPath)) {
      const data = fs.readFileSync(tradeHistoryPath, 'utf8');
      return JSON.parse(data);
    } else {
      fs.writeFileSync(tradeHistoryPath, JSON.stringify(defaultTrades, null, 2), 'utf8');
      return defaultTrades;
    }
  } catch (err) {
    console.error("Error loading trades", err);
    return defaultTrades;
  }
});

// IPC Handler: Save / Append Trade History
ipcMain.handle('save-trade', (event, trade) => {
  ensureDirectories();
  try {
    let trades = [];
    if (fs.existsSync(tradeHistoryPath)) {
      const data = fs.readFileSync(tradeHistoryPath, 'utf8');
      trades = JSON.parse(data);
    }
    trades.unshift(trade); // Add new trade to top
    // Limit to 100 historical trades to prevent excessive memory usage
    if (trades.length > 100) trades = trades.slice(0, 100);
    
    fs.writeFileSync(tradeHistoryPath, JSON.stringify(trades, null, 2), 'utf8');
    return { success: true, trades };
  } catch (err) {
    console.error("Error saving trade", err);
    return { success: false, error: err.message };
  }
});

// IPC Handler: Append Activity Log File
ipcMain.handle('append-log', (event, message) => {
  ensureDirectories();
  try {
    const timestamp = new Date().toISOString();
    const logLine = `[${timestamp}] ${message}\n`;
    fs.appendFileSync(activityLogPath, logLine, 'utf8');
    return { success: true };
  } catch (err) {
    console.error("Error appending log", err);
    return { success: false, error: err.message };
  }
});

// IPC Handler: Open Local Directory in Windows Explorer
ipcMain.handle('open-directory', async (event, targetType) => {
  ensureDirectories();
  let targetPath = appDirRoot;
  if (targetType === 'logs') targetPath = logsDir;
  if (targetType === 'config') targetPath = configDir;

  try {
    await shell.openPath(targetPath);
    return { success: true };
  } catch (err) {
    console.error("Error opening path", err);
    return { success: false, error: err.message };
  }
});

// IPC Handler: Clean Data (Wipe Logs and Reset Trades)
ipcMain.handle('clean-data', () => {
  ensureDirectories();
  try {
    // Reset trade history
    fs.writeFileSync(tradeHistoryPath, JSON.stringify(defaultTrades, null, 2), 'utf8');
    
    // Wipe or truncate activity log
    const timestamp = new Date().toISOString();
    fs.writeFileSync(activityLogPath, `[${timestamp}] SYSTEM LOG WIPE EXECUTED - REBOOTING LOGSTREAM...\n`, 'utf8');
    
    return { success: true };
  } catch (err) {
    console.error("Error wiping data", err);
    return { success: false, error: err.message };
  }
});
