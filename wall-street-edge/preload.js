const { contextBridge, ipcRenderer } = require('electron');

// Expose safe, structured APIs to the UI renderer process
contextBridge.exposeInMainWorld('electronAPI', {
  // Window control APIs
  windowControl: (action) => ipcRenderer.send('window-control', action),
  quitApp: () => ipcRenderer.send('quit-app'),
  minimizeToTray: () => ipcRenderer.send('minimize-to-tray'),
  getPaths: () => ipcRenderer.invoke('get-paths'),
  loadConfig: () => ipcRenderer.invoke('load-config'),
  saveConfig: (config) => ipcRenderer.invoke('save-config', config),
  loadTrades: () => ipcRenderer.invoke('load-trades'),
  saveTrade: (trade) => ipcRenderer.invoke('save-trade', trade),
  appendLog: (message) => ipcRenderer.invoke('append-log', message),
  openDirectory: (targetType) => ipcRenderer.invoke('open-directory', targetType),
  cleanData: () => ipcRenderer.invoke('clean-data'),
  analyzeMarket: (payload) => ipcRenderer.invoke('analyze-market', payload),
  testMt5Connection: (credentials) => ipcRenderer.invoke('mt5-test-connection', credentials),
  executeMt5Trade: (payload) => ipcRenderer.invoke('mt5-execute-trade', payload),
  mt5Action: (payload) => ipcRenderer.invoke('mt5-action', payload)
});
