document.addEventListener('DOMContentLoaded', async () => {
  const hasElectronAPI = typeof window.electronAPI !== 'undefined';

  const brokers = {
    Deriv: {
      servers: ["Deriv-Demo", "Deriv-Server", "Deriv-Server-02"],
      symbols: ["V75", "V100", "V25", "XAUUSD"]
    },
    Exness: {
      servers: ["Exness-MT5-Trial", "Exness-MT5-Trial2", "Exness-MT5-Real", "Exness-MT5-Real2", "Exness-MT5-Real3"],
      symbols: ["XAUUSD", "EURUSD", "GBPUSD", "US30", "BTCUSD"]
    },
    Weltrade: {
      servers: ["Weltrade-Demo", "Weltrade-Live"],
      symbols: ["XAUUSD", "EURUSD", "GBPUSD", "BTCUSD"]
    },
    JustMarkets: {
      servers: ["JustMarkets-Demo", "JustMarkets-Real", "JustMarkets-Real2"],
      symbols: ["XAUUSD", "EURUSD", "GBPUSD", "US30"]
    },
    XM: {
      servers: ["XMGlobal-MT5-Demo", "XMGlobal-MT5-Real"],
      symbols: ["XAUUSD", "EURUSD", "GBPUSD", "BTCUSD"]
    },
    ICMarkets: {
      servers: ["ICMarkets-Demo", "ICMarkets-MT5"],
      symbols: ["XAUUSD", "EURUSD", "GBPUSD", "US30", "BTCUSD"]
    }
  };

  const assetSpecs = {
    XAUUSD: { base: 2350.00, decimals: 2, step: 0.15, title: "XAUUSD - GOLD SPECULATOR" },
    EURUSD: { base: 1.08500, decimals: 5, step: 0.00008, title: "EURUSD - EURO SPOT" },
    GBPUSD: { base: 1.26800, decimals: 5, step: 0.00010, title: "GBPUSD - CABLE SPOT" },
    US30: { base: 39420.00, decimals: 1, step: 1.5, title: "US30 - DOW JONES INDEX" },
    BTCUSD: { base: 66850.00, decimals: 0, step: 12.0, title: "BTCUSD - BITCOIN SPECIALIST" },
    V75: { base: 254180.00, decimals: 2, step: 6.5, title: "VOLATILITY 75 INDEX" },
    V100: { base: 18450.00, decimals: 2, step: 1.8, title: "VOLATILITY 100 INDEX" },
    V25: { base: 3240.00, decimals: 2, step: 0.6, title: "VOLATILITY 25 INDEX" }
  };

  const el = (id) => document.getElementById(id);
  const navButtons = [...document.querySelectorAll('.nav-pill')];
  const screens = [...document.querySelectorAll('.screen')];
  const tradingCanvas = el('trading-canvas');
  const ctx = tradingCanvas.getContext('2d');

  const state = {
    armed: false,
    activeAsset: "XAUUSD",
    broker: "Deriv",
    mt5Login: "",
    mt5Server: "Deriv-Demo",
    mt5Password: "",
    mt5Verified: false,
    mt5SessionCredentials: null,
    savedSymbols: {},
    customSymbols: [],
    account: null,
    openPositions: [],
    closeAtProfitTarget: null,
    symbolInfo: {},
    chartSymbolIndex: 0,
    lastMarketPoll: 0,
    lastTradePoll: 0,
    profileName: "Trader",
    riskPerTrade: 1,
    maxDailyDrawdown: 5,
    profitTarget: 1000,
    minConfidence: 90,
    microShield: true,
    sounds: true,
    netGains: 0,
    tradeStats: { total: 0, wins: 0, losses: 0 },
    currentPrice: 0,
    lastPrice: 0,
    candles: [],
    activeTrades: [],
    scanState: "IDLE",
    scanTimer: 0,
    analysisInFlight: false,
    latestAnalysis: null,
    striking: false
  };

  const maxCandles = 42;
  const candleDuration = 70;
  let candleTimer = 0;

  function navigate(screenName) {
    navButtons.forEach((button) => button.classList.toggle('active', button.dataset.screen === screenName));
    screens.forEach((screen) => screen.classList.toggle('active', screen.id === `screen-${screenName}`));
    if (screenName === "home") setTimeout(resizeCanvas, 50);
  }

  navButtons.forEach((button) => {
    button.addEventListener('click', () => navigate(button.dataset.screen));
  });

  el('home-link-mt5-btn').addEventListener('click', () => navigate('mt5'));

  function populateBrokers() {
    const select = el('mt5-broker-select');
    select.innerHTML = Object.keys(brokers).map((broker) => `<option value="${broker}">${broker}</option>`).join('');
    select.value = state.broker;
    populateServers();

    el('broker-library').innerHTML = Object.entries(brokers).map(([broker, data]) => `
      <button class="broker-card ${broker === state.broker ? 'active' : ''}" data-broker="${broker}">
        <strong>${broker}</strong>
        <span>${data.servers.length} servers</span>
        <small>${data.symbols.join(', ')}</small>
      </button>
    `).join('');

    [...document.querySelectorAll('.broker-card')].forEach((card) => {
      card.addEventListener('click', () => {
        state.broker = card.dataset.broker;
        state.mt5Server = brokers[state.broker].servers[0];
        populateBrokers();
        renderSymbols();
        saveLocalConfig();
      });
    });
  }

  function populateServers() {
    const serverSelect = el('mt5-server-input');
    const servers = brokers[state.broker]?.servers || [];
    serverSelect.innerHTML = servers.map((server) => `<option value="${server}">${server}</option>`).join('');
    serverSelect.value = servers.includes(state.mt5Server) ? state.mt5Server : servers[0];
    state.mt5Server = serverSelect.value;
  }

  function currentSymbolCatalog() {
    const base = brokers[state.broker]?.symbols || Object.keys(assetSpecs);
    return [...new Set([...base, ...state.customSymbols, ...Object.keys(state.savedSymbols)])];
  }

  function renderSymbols(selectedSymbol = null) {
    const catalog = currentSymbolCatalog();
    el('asset-focus-hint').textContent = `${state.broker} symbol catalog`;
    el('available-symbols').innerHTML = catalog.map((symbol) => `
      <button class="symbol-row" data-symbol="${symbol}">
        <strong>${symbol}</strong>
        <span>${assetSpecs[symbol]?.title || symbol}</span>
      </button>
    `).join('');

    [...document.querySelectorAll('#available-symbols .symbol-row')].forEach((row) => {
      row.addEventListener('click', () => openSymbolConfig(row.dataset.symbol));
    });

    const saved = Object.values(state.savedSymbols);
    el('saved-symbol-count').textContent = String(saved.length);
    el('saved-symbols').innerHTML = saved.length ? saved.map((symbol) => `
      <button class="saved-symbol ${symbol.name === selectedSymbol ? 'active' : ''}" data-symbol="${symbol.name}">
        <strong>${symbol.name}</strong>
        <span>${symbol.action} | ${symbol.lotSize} lots | ${symbol.activeTrades} active</span>
      </button>
    `).join('') : '<div class="empty-state">No symbols saved yet.</div>';

    [...document.querySelectorAll('#saved-symbols .saved-symbol')].forEach((row) => {
      row.addEventListener('click', () => openSymbolConfig(row.dataset.symbol));
    });
  }

  function openSymbolConfig(symbol) {
    const config = state.savedSymbols[symbol] || {
      name: symbol,
      action: "BOTH",
      lotSize: 0.10,
      maxTrades: 3,
      activeTrades: 1,
      tpPoints: 80,
      slPoints: 50,
      style: "SCALP",
      trailingProfit: 3
    };
    el('symbol-config-name').value = config.name;
    el('symbol-action').value = config.action;
    el('symbol-lot-size').value = config.lotSize;
    el('symbol-max-trades').value = config.maxTrades;
    el('symbol-active-trades').value = config.activeTrades;
    el('symbol-tp-points').value = config.tpPoints ?? 80;
    el('symbol-sl-points').value = config.slPoints ?? 50;
    el('symbol-style').value = config.style || "SCALP";
    el('symbol-trailing-profit').value = config.trailingProfit ?? 3;
    el('configuring-symbol-label').textContent = `Configuring ${config.name}`;
    state.activeAsset = symbol;
    loadChartForSymbol(symbol);
    renderSymbols(symbol);
    showToast("SYMBOL SELECTED", `${symbol} rules ready to edit.`);
  }

  el('symbol-config-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const name = el('symbol-config-name').value || state.activeAsset;
    state.savedSymbols[name] = {
      name,
      action: el('symbol-action').value,
      lotSize: Number(el('symbol-lot-size').value || 0.1),
      maxTrades: Number(el('symbol-max-trades').value || 3),
      activeTrades: Number(el('symbol-active-trades').value || 1),
      tpPoints: Number(el('symbol-tp-points').value || 0),
      slPoints: Number(el('symbol-sl-points').value || 0),
      style: el('symbol-style').value,
      trailingProfit: Number(el('symbol-trailing-profit').value || 0)
    };
    state.activeAsset = name;
    await saveLocalConfig();
    renderSymbols(name);
    showToast("SYMBOL SAVED", `${name} automation rules saved locally.`);
  });

  el('custom-symbol-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const rawSymbol = el('custom-symbol-input').value.trim();
    if (!rawSymbol) return;
    const symbol = rawSymbol.toUpperCase();
    if (!state.customSymbols.includes(symbol)) state.customSymbols.push(symbol);
    el('custom-symbol-input').value = "";
    openSymbolConfig(symbol);
    await saveLocalConfig();
    showToast("CUSTOM SYMBOL ADDED", `${symbol} added to the symbol catalog.`);
  });

  function resizeCanvas() {
    const rect = tradingCanvas.getBoundingClientRect();
    tradingCanvas.width = Math.max(1, Math.floor(rect.width));
    tradingCanvas.height = Math.max(1, Math.floor(rect.height));
  }

  window.addEventListener('resize', resizeCanvas);

  function resetAsset(symbol) {
    const spec = assetSpecs[symbol] || { decimals: 5, title: symbol };
    state.activeAsset = symbol;
    state.candles = [];
    state.currentPrice = 0;
    state.lastPrice = 0;
    el('chart-asset-title').textContent = spec.title || symbol;
    el('chart-source-label').textContent = state.mt5Verified ? "Loading MT5 live candles..." : "Connect MT5 to show real live candles";
    updatePriceUI();
  }

  async function loadChartForSymbol(symbol = state.activeAsset) {
    resetAsset(symbol);
    await fetchLiveMarket(symbol);
  }

  function drawChart() {
    if (!tradingCanvas.width) return;
    const width = tradingCanvas.width;
    const height = tradingCanvas.height;
    ctx.clearRect(0, 0, width, height);
    if (!state.candles.length) {
      ctx.fillStyle = "rgba(255,255,255,0.08)";
      ctx.font = "600 16px Outfit";
      ctx.fillText(state.mt5Verified ? "Waiting for MT5 candles..." : "Connect MT5 to display real live chart data", 34, 60);
      return;
    }

    const padding = 34;
    const chartWidth = width - padding * 2;
    const chartHeight = height - padding * 2;
    let high = Math.max(...state.candles.map((c) => c.high));
    let low = Math.min(...state.candles.map((c) => c.low));
    const spread = Math.max(high - low, Number.EPSILON);
    high += spread * 0.15;
    low -= spread * 0.15;
    const range = high - low;
    const getX = (index) => padding + (index / (maxCandles - 1)) * chartWidth;
    const getY = (value) => padding + chartHeight - ((value - low) / range) * chartHeight;

    ctx.strokeStyle = "rgba(255,255,255,0.045)";
    ctx.lineWidth = 1;
    for (let i = 0; i <= 6; i++) {
      const y = padding + (i / 6) * chartHeight;
      ctx.beginPath();
      ctx.moveTo(padding, y);
      ctx.lineTo(padding + chartWidth, y);
      ctx.stroke();
    }

    ctx.strokeStyle = "rgba(212,175,55,0.28)";
    ctx.setLineDash([6, 6]);
    ctx.beginPath();
    ctx.moveTo(padding, getY(high - spread * 0.16));
    ctx.lineTo(padding + chartWidth, getY(high - spread * 0.16));
    ctx.stroke();
    ctx.beginPath();
    ctx.moveTo(padding, getY(low + spread * 0.16));
    ctx.lineTo(padding + chartWidth, getY(low + spread * 0.16));
    ctx.stroke();
    ctx.setLineDash([]);

    state.candles.forEach((candle, index) => {
      const bullish = candle.close >= candle.open;
      const color = bullish ? "#34c759" : "#ff3b30";
      const x = getX(index);
      const bodyWidth = Math.max(5, chartWidth / maxCandles - 7);
      ctx.strokeStyle = color;
      ctx.lineWidth = 1.4;
      ctx.beginPath();
      ctx.moveTo(x, getY(candle.high));
      ctx.lineTo(x, getY(candle.low));
      ctx.stroke();
      ctx.fillStyle = color;
      ctx.fillRect(x - bodyWidth / 2, Math.min(getY(candle.open), getY(candle.close)), bodyWidth, Math.max(2, Math.abs(getY(candle.open) - getY(candle.close))));
    });

    state.activeTrades.forEach((trade) => {
      const y = getY(trade.entryPrice);
      ctx.strokeStyle = trade.type === "BUY" ? "rgba(52,199,89,0.75)" : "rgba(255,59,48,0.75)";
      ctx.setLineDash([3, 3]);
      ctx.beginPath();
      ctx.moveTo(padding, y);
      ctx.lineTo(padding + chartWidth, y);
      ctx.stroke();
      ctx.setLineDash([]);
    });

    if (state.currentPrice) {
      const priceY = getY(state.currentPrice);
      ctx.strokeStyle = "rgba(212,175,55,0.6)";
      ctx.beginPath();
      ctx.moveTo(padding, priceY);
      ctx.lineTo(padding + chartWidth, priceY);
      ctx.stroke();
    }
  }

  function tickPrice() {
    if (!state.mt5Verified) return updatePriceUI();
    const now = Date.now();
    if (now - state.lastMarketPoll > 3000) {
      state.lastMarketPoll = now;
      fetchLiveMarket(state.activeAsset);
    }
    updatePriceUI();
  }

  function updatePriceUI() {
    const spec = assetSpecs[state.activeAsset] || assetSpecs.XAUUSD;
    const decimals = state.symbolInfo[state.activeAsset]?.digits ?? spec.decimals ?? 5;
    el('live-bid-price').textContent = state.currentPrice ? state.currentPrice.toFixed(decimals) : "--";
    el('overlay-symbol').textContent = state.activeAsset;
    el('overlay-price').textContent = state.currentPrice ? state.currentPrice.toFixed(decimals) : "--";
    const up = state.currentPrice >= state.lastPrice;
    el('price-trend-arrow').textContent = up ? "▲" : "▼";
    el('price-trend-arrow').className = `price-direction ${up ? 'up' : 'down'}`;
  }

  async function fetchLiveMarket(symbol) {
    if (!state.mt5Verified || !state.mt5SessionCredentials || !hasElectronAPI) return;
    const result = await window.electronAPI.mt5Action({
      action: "rates",
      credentials: state.mt5SessionCredentials,
      symbol,
      timeframe: "M1",
      count: maxCandles
    });
    if (result.status !== "success") {
      el('chart-source-label').textContent = result.message || "Unable to load MT5 candles";
      return;
    }
    state.candles = result.candles || [];
    state.symbolInfo[symbol] = result.symbol_info || {};
    state.lastPrice = state.currentPrice || Number(result.candles?.[result.candles.length - 1]?.close || 0);
    const tickBid = Number(result.tick?.bid || 0);
    state.currentPrice = tickBid || Number(result.candles?.[result.candles.length - 1]?.close || 0);
    el('chart-source-label').textContent = `MT5 ${result.timeframe} live candles`;
    updatePriceUI();
  }

  async function requestBrainAnalysis() {
    if (state.analysisInFlight) return;
    state.analysisInFlight = true;
    try {
      const payload = {
        symbol: state.activeAsset,
        candles: state.candles,
        minConfidence: state.minConfidence,
        riskPerTrade: state.riskPerTrade,
        account: state.account,
        symbolConfig: state.savedSymbols[state.activeAsset] || {}
      };
      const result = hasElectronAPI && window.electronAPI.analyzeMarket
        ? await window.electronAPI.analyzeMarket(payload)
        : { success: false, error: "Desktop brain service unavailable." };
      state.latestAnalysis = result.success ? result.analysis : {
        action: "WAIT",
        confidence: 0,
        approved: false,
        reason: result.error,
        setup: "OFFLINE"
      };
    } finally {
      state.analysisInFlight = false;
    }
  }

  function runBotBrain() {
    if (!state.armed || state.striking) return;
    state.scanTimer++;
    if (state.scanState === "IDLE") {
      state.scanState = "SCANNING";
      state.scanTimer = 0;
      el('chart-scanning-layer').classList.add('active');
      el('scan-status-text').textContent = "SCANNING SAVED SYMBOL RULES...";
      appendTerminalLog("SPECTER AI", `Scanning ${state.activeAsset} candles against saved symbol rules.`);
    }
    if (state.scanState === "SCANNING" && state.scanTimer === 100) requestBrainAnalysis();
    if (state.scanState === "SCANNING" && state.scanTimer > 190 && !state.analysisInFlight) {
      const analysis = state.latestAnalysis;
      if (!analysis) return;
      el('scan-status-text').textContent = `${analysis.setup}: ${analysis.confidence}%`;
      appendTerminalLog("SPECTER AI", `${analysis.reason || "Analysis completed."} Confidence ${analysis.confidence}%.`);
      if (analysis.approved && symbolAllowsTrade(analysis.tradeType)) {
        state.scanState = "READY";
        state.scanTimer = 0;
      } else {
        resetScanner();
      }
    }
    if (state.scanState === "READY" && state.scanTimer > 90) executeTradeGate();
  }

  function symbolAllowsTrade(tradeType) {
    const config = state.savedSymbols[state.activeAsset];
    if (!config) return false;
    const sameSymbolOpen = state.openPositions.filter((position) => position.symbol === state.activeAsset).length;
    if (sameSymbolOpen >= Number(config.activeTrades || 1)) return false;
    return config.action === "BOTH" || config.action === tradeType;
  }

  function calculateStops(tradeType, config) {
    const point = Number(state.symbolInfo[state.activeAsset]?.point || 0);
    const price = Number(state.currentPrice || 0);
    if (!point || !price || !config) return { sl: undefined, tp: undefined };

    const tpDistance = Number(config.tpPoints || 0) * point;
    const slDistance = Number(config.slPoints || 0) * point;
    return {
      tp: tpDistance ? (tradeType === "BUY" ? price + tpDistance : price - tpDistance) : undefined,
      sl: slDistance ? (tradeType === "BUY" ? price - slDistance : price + slDistance) : undefined
    };
  }

  function resetScanner() {
    state.scanState = "IDLE";
    state.scanTimer = 0;
    state.latestAnalysis = null;
    el('scan-status-text').textContent = "SCANNING CHANNELS...";
  }

  async function executeTradeGate() {
    if (state.striking) return;
    state.striking = true;
    const analysis = state.latestAnalysis;
    const config = state.savedSymbols[state.activeAsset];
    const tradeType = analysis?.tradeType || "BUY";
    const lotSize = Number(config?.lotSize || 0.1);
    const spec = assetSpecs[state.activeAsset] || assetSpecs.XAUUSD;
    const decimals = state.symbolInfo[state.activeAsset]?.digits ?? spec.decimals ?? 5;
    const stops = calculateStops(tradeType, config);
    el('strike-details-text').textContent = `${tradeType} ${lotSize} Lots ${state.activeAsset} @ ${state.currentPrice ? state.currentPrice.toFixed(decimals) : "market"}`;
    el('strike-overlay-indicator').classList.add('active');
    state.activeTrades.push({ type: tradeType, entryPrice: state.currentPrice });
    playTone(880, 0.12);
    appendTerminalLog("MAMBA CORE", `Trade gate opened: ${tradeType} ${state.activeAsset}, ${lotSize} lots.`);

    if (!state.mt5Verified || !state.mt5SessionCredentials || !hasElectronAPI) {
      appendTerminalLog("MT5", "Execution blocked until MT5 is connected and verified.");
      showToast("MT5 REQUIRED", "Connect MT5 before live automated orders.", "error");
      closeStrikeOverlay();
      return;
    }

    try {
      const result = await window.electronAPI.executeMt5Trade({
        credentials: state.mt5SessionCredentials,
        order: {
          symbol: state.activeAsset,
          type: tradeType,
          volume: lotSize,
          sl: stops.sl,
          tp: stops.tp,
          comment: "WallStreetEdge"
        }
      });
      const ticket = {
        timestamp: new Date().toISOString(),
        asset: state.activeAsset,
        type: tradeType,
        lots: lotSize,
        confidence: analysis?.confidence || 0,
        status: result.status === "success" ? "OPENED" : "REJECTED",
        orderTicket: result.order_ticket,
        entryPrice: result.price || state.currentPrice,
        profit: 0,
        error: result.status === "success" ? undefined : result.message
      };
      await window.electronAPI.saveTrade(ticket);
      if (result.status === "success") {
        state.tradeStats.total++;
        await refreshTradeCenter();
        playTone(1175, 0.16);
        appendTerminalLog("MT5", `Order opened. Ticket #${result.order_ticket}.`);
        showToast("MT5 ORDER OPENED", `Ticket #${result.order_ticket} accepted.`);
      } else {
        playTone(220, 0.22);
        appendTerminalLog("MT5", `Order rejected: ${result.message}`);
        showToast("ORDER REJECTED", result.message || "MT5 rejected the order.", "error");
      }
    } catch (err) {
      playTone(220, 0.22);
      appendTerminalLog("MT5", `Execution error: ${err.message}`);
      showToast("EXECUTION ERROR", err.message, "error");
    }

    closeStrikeOverlay();
  }

  function closeStrikeOverlay() {
    setTimeout(() => {
      el('strike-overlay-indicator').classList.remove('active');
      state.striking = false;
      resetScanner();
      updateMetrics();
    }, 900);
  }

  function setBotArmed(armed) {
    state.armed = armed;
    el('bot-power-label').textContent = armed ? "Stop Automated Trading" : "Start Automated Trading";
    el('bot-power-button').classList.toggle('active', armed);
    el('arm-tag').textContent = armed ? "ARMED" : "DISARMED";
    el('core-status-text').textContent = armed ? "ACTIVE & SCANNING" : "STANDBY";
    el('core-status-dot').classList.toggle('active', armed);
    el('home-status-copy').textContent = armed
      ? "The bot is scanning saved symbols and will only execute through verified MT5."
      : "Connect MT5, choose symbols, then activate automated trading.";
    el('bot-overlay').classList.toggle('visible', armed);
    el('overlay-state').textContent = armed ? "Monitoring" : "Stopped";
    playTone(armed ? 660 : 330, 0.12);
    appendTerminalLog("SYSTEM", armed ? "Automated trading activated." : "Automated trading stopped.");
    saveLocalConfig();
  }

  el('bot-power-button').addEventListener('click', () => {
    if (!state.armed && Object.keys(state.savedSymbols).length === 0) {
      showToast("NO SYMBOLS SAVED", "Save at least one symbol before activating.", "error");
      navigate('symbols');
      return;
    }
    setBotArmed(!state.armed);
  });

  el('mt5-broker-select').addEventListener('change', () => {
    state.broker = el('mt5-broker-select').value;
    state.mt5Server = brokers[state.broker].servers[0];
    state.mt5Verified = false;
    populateBrokers();
    renderSymbols();
    updateMt5Status();
    loadChartForSymbol(state.activeAsset);
    saveLocalConfig();
  });

  el('mt5-server-input').addEventListener('change', () => {
    state.mt5Server = el('mt5-server-input').value;
    saveLocalConfig();
  });

  el('mt5-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    const credentials = {
      broker: el('mt5-broker-select').value,
      server: el('mt5-server-input').value,
      login: el('mt5-login-input').value.trim(),
      password: el('mt5-password-input').value
    };
    if (!credentials.login || !credentials.password || !credentials.server) {
      showToast("MISSING DETAILS", "Enter broker, server, login, and password.", "error");
      return;
    }
    el('mt5-badge-status').textContent = "CONNECTING...";
    el('mt5-badge-status').className = "mt5-status-badge connecting";

    if (!hasElectronAPI || !window.electronAPI.testMt5Connection) {
      state.mt5Verified = false;
      updateMt5Status("BACKEND OFFLINE");
      showToast("BRIDGE OFFLINE", "Electron backend is not available.", "error");
      return;
    }

    const result = await window.electronAPI.testMt5Connection(credentials);
    if (result.status === "success") {
      state.broker = credentials.broker;
      state.mt5Login = credentials.login;
      state.mt5Server = credentials.server;
      state.mt5Password = credentials.password;
      state.mt5Verified = true;
      state.mt5SessionCredentials = credentials;
      updateMt5Status();
      await saveLocalConfig();
      showToast("MT5 CONNECTED", `${credentials.broker} account ${credentials.login} verified.`);
      appendTerminalLog("MT5", `Connected to ${credentials.broker} account ${credentials.login}.`);
      await refreshTradeCenter();
      await loadChartForSymbol(state.activeAsset);
    } else {
      state.mt5Verified = false;
      state.mt5SessionCredentials = null;
      updateMt5Status("VERIFY FAILED");
      showToast("MT5 VERIFY FAILED", result.message || "Unable to verify MT5.", "error");
      appendTerminalLog("MT5", result.message || "Verification failed.");
    }
  });

  function updateMt5Status(override = null) {
    const label = override || (state.mt5Verified ? "ONLINE & VERIFIED" : "DISCONNECTED");
    const linked = state.mt5Verified && !override;
    el('mt5-badge-status').textContent = label;
    el('mt5-badge-status').className = `mt5-status-badge ${linked ? 'linked' : 'disconnected'}`;
    el('mt5-home-status').textContent = label;
  }

  async function restoreMt5Session() {
    if (!state.mt5SessionCredentials || !hasElectronAPI || !window.electronAPI.testMt5Connection) return;
    el('mt5-badge-status').textContent = "RESTORING...";
    el('mt5-badge-status').className = "mt5-status-badge connecting";
    const result = await window.electronAPI.testMt5Connection(state.mt5SessionCredentials);
    if (result.status === "success") {
      state.mt5Verified = true;
      state.account = result.account || state.account;
      updateMt5Status();
      appendTerminalLog("MT5", `Restored saved ${state.broker} session for account ${state.mt5Login}.`);
      await refreshTradeCenter();
      await loadChartForSymbol(state.activeAsset);
    } else {
      state.mt5Verified = false;
      updateMt5Status("VERIFY FAILED");
      appendTerminalLog("MT5", `Saved session could not be restored: ${result.message}`);
    }
  }

  async function refreshTradeCenter() {
    if (!state.mt5Verified || !state.mt5SessionCredentials || !hasElectronAPI) {
      renderTradeCenter();
      return;
    }
    const accountResult = await window.electronAPI.mt5Action({
      action: "account_info",
      credentials: state.mt5SessionCredentials
    });
    if (accountResult.status === "success") state.account = accountResult.account;

    const positionsResult = await window.electronAPI.mt5Action({
      action: "positions",
      credentials: state.mt5SessionCredentials
    });
    if (positionsResult.status === "success") state.openPositions = positionsResult.positions || [];

    renderTradeCenter();
    await enforceProfitTargetClose();
    await enforceSymbolExitRules();
  }

  function renderTradeCenter() {
    const balance = Number(state.account?.balance || 0);
    const equity = Number(state.account?.equity || 0);
    const floating = state.openPositions.reduce((sum, position) => sum + Number(position.profit || 0), 0);
    el('account-balance-val').textContent = state.account ? formatMoney(balance) : "--";
    el('trade-balance-val').textContent = state.account ? formatMoney(balance) : "--";
    el('trade-equity-val').textContent = state.account ? formatMoney(equity) : "--";
    el('open-trade-count').textContent = String(state.openPositions.length);
    el('floating-profit-val').textContent = formatMoney(floating);

    el('open-trades-list').innerHTML = state.openPositions.length ? state.openPositions.map((position) => {
      const type = Number(position.type) === 0 ? "BUY" : "SELL";
      const profit = Number(position.profit || 0);
      return `
        <div class="trade-row">
          <div>
            <strong>${position.symbol} ${type}</strong>
            <span>Ticket ${position.ticket} | ${position.volume} lots</span>
          </div>
          <div>
            <strong class="${profit >= 0 ? 'text-green' : 'text-red'}">${formatMoney(profit)}</strong>
            <span>SL ${position.sl || "--"} | TP ${position.tp || "--"}</span>
          </div>
        </div>
      `;
    }).join("") : '<div class="empty-state">No open MT5 positions.</div>';
  }

  function formatMoney(value) {
    return `${value >= 0 ? "$" : "-$"}${Math.abs(value).toLocaleString("en-US", { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  }

  async function closeTrades(action, profitTarget = null) {
    if (!state.mt5Verified || !state.mt5SessionCredentials || !hasElectronAPI) {
      showToast("MT5 REQUIRED", "Connect MT5 before closing trades.", "error");
      return;
    }
    const result = await window.electronAPI.mt5Action({
      action,
      credentials: state.mt5SessionCredentials,
      profitTarget
    });
    if (result.status === "success") {
      playTone(520, 0.18);
      showToast("CLOSE REQUEST SENT", `${result.closed?.length || 0} close operations returned.`);
      appendTerminalLog("MT5", `${action} completed. Floating P/L was ${formatMoney(Number(result.total_profit || 0))}.`);
    } else if (result.status === "waiting") {
      appendTerminalLog("MT5", `Profit target waiting: ${formatMoney(Number(result.total_profit || 0))} floating.`);
    } else {
      showToast("CLOSE FAILED", result.message || "MT5 close action failed.", "error");
    }
    await refreshTradeCenter();
  }

  async function enforceProfitTargetClose() {
    if (!state.closeAtProfitTarget) return;
    const floating = state.openPositions.reduce((sum, position) => sum + Number(position.profit || 0), 0);
    if (floating >= state.closeAtProfitTarget) {
      const target = state.closeAtProfitTarget;
      state.closeAtProfitTarget = null;
      await closeTrades("close_profit_target", target);
    }
  }

  async function enforceSymbolExitRules() {
    if (!state.armed || !state.mt5Verified || !state.mt5SessionCredentials || !hasElectronAPI) return;
    for (const position of state.openPositions) {
      const config = state.savedSymbols[position.symbol];
      const quickClose = Number(config?.trailingProfit || 0);
      if (quickClose > 0 && Number(position.profit || 0) >= quickClose) {
        const result = await window.electronAPI.mt5Action({
          action: "close_ticket",
          credentials: state.mt5SessionCredentials,
          ticket: position.ticket
        });
        if (result.status === "success") {
          playTone(760, 0.16);
          appendTerminalLog("MAMBA EXIT", `${position.symbol} ticket ${position.ticket} closed at quick profit target.`);
          showToast("QUICK PROFIT CLOSED", `${position.symbol} ticket ${position.ticket} closed.`);
        }
      }
    }
  }

  function syncSettingsForm() {
    el('profile-name-input').value = state.profileName;
    el('risk-trade-input').value = state.riskPerTrade;
    el('risk-trade-val').textContent = `${Number(state.riskPerTrade).toFixed(1)}%`;
    el('max-drawdown-input').value = state.maxDailyDrawdown;
    el('max-drawdown-val').textContent = `${Number(state.maxDailyDrawdown).toFixed(1)}%`;
    el('profit-target-input').value = state.profitTarget;
    el('confidence-input').value = state.minConfidence;
    el('confidence-val').textContent = `${state.minConfidence}%`;
    el('micro-shield-toggle').checked = state.microShield;
    el('sound-toggle').checked = state.sounds;
  }

  ['risk-trade-input', 'max-drawdown-input', 'confidence-input'].forEach((id) => {
    el(id).addEventListener('input', () => {
      state.riskPerTrade = Number(el('risk-trade-input').value);
      state.maxDailyDrawdown = Number(el('max-drawdown-input').value);
      state.minConfidence = Number(el('confidence-input').value);
      syncSettingsForm();
    });
  });

  el('settings-form').addEventListener('submit', async (event) => {
    event.preventDefault();
    state.profileName = el('profile-name-input').value.trim() || "Trader";
    state.riskPerTrade = Number(el('risk-trade-input').value);
    state.maxDailyDrawdown = Number(el('max-drawdown-input').value);
    state.profitTarget = Number(el('profit-target-input').value || 1000);
    state.minConfidence = Number(el('confidence-input').value);
    state.microShield = el('micro-shield-toggle').checked;
    state.sounds = el('sound-toggle').checked;
    await saveLocalConfig();
    showToast("SETTINGS SAVED", "Profile and risk rules saved locally.");
  });

  el('open-appdata-btn').addEventListener('click', async () => {
    if (!hasElectronAPI) return showToast("BACKEND OFFLINE", "Local directory cannot be opened.", "error");
    const result = await window.electronAPI.openDirectory('root');
    showToast(result.success ? "LOCAL DATA OPENED" : "OPEN FAILED", result.success ? "Windows Explorer opened." : result.error, result.success ? "info" : "error");
  });

  el('purge-data-btn').addEventListener('click', async () => {
    if (!confirm("Delete local trade logs and reset history?")) return;
    if (!hasElectronAPI) return showToast("BACKEND OFFLINE", "Local data cannot be purged.", "error");
    const result = await window.electronAPI.cleanData();
    if (result.success) {
      state.netGains = 0;
      state.tradeStats = { total: 0, wins: 0, losses: 0 };
      updateMetrics();
      showToast("LOGS PURGED", "Local trade history was reset.");
    }
  });

  el('refresh-trades-btn').addEventListener('click', () => refreshTradeCenter());
  el('close-profitable-btn').addEventListener('click', () => closeTrades("close_profitable"));
  el('close-all-btn').addEventListener('click', () => {
    if (confirm("Close every open MT5 position?")) closeTrades("close_all");
  });
  el('profit-target-close-form').addEventListener('submit', (event) => {
    event.preventDefault();
    const target = Number(el('profit-target-close-input').value || 0);
    if (target <= 0) return showToast("INVALID TARGET", "Enter a profit target above zero.", "error");
    state.closeAtProfitTarget = target;
    showToast("AUTO CLOSE ARMED", `Open trades will close when floating profit reaches ${formatMoney(target)}.`);
  });

  el('next-chart-btn').addEventListener('click', () => cycleChart(1));
  el('prev-chart-btn').addEventListener('click', () => cycleChart(-1));

  function cycleChart(direction) {
    const symbols = Object.keys(state.savedSymbols);
    if (!symbols.length) return showToast("NO SAVED SYMBOLS", "Save symbols to cycle charts.", "error");
    state.chartSymbolIndex = (state.chartSymbolIndex + direction + symbols.length) % symbols.length;
    loadChartForSymbol(symbols[state.chartSymbolIndex]);
  }

  el('support-form').addEventListener('submit', (event) => {
    event.preventDefault();
    const input = el('support-input');
    const text = input.value.trim();
    if (!text) return;
    addSupportMessage(text, "user");
    input.value = "";
    addSupportMessage(getSupportReply(text), "bot");
  });

  function addSupportMessage(text, role) {
    const message = document.createElement('div');
    message.className = `support-message support-${role}`;
    message.textContent = text;
    el('support-chat').appendChild(message);
    el('support-chat').scrollTop = el('support-chat').scrollHeight;
  }

  function getSupportReply(text) {
    const lower = text.toLowerCase();
    if (lower.includes("mt5") || lower.includes("login")) return "Open MT5 Gateway, select broker and server, enter your numeric login and trader password, then Connect And Save. MT5 and Python must be installed on this PC for verification.";
    if (lower.includes("symbol")) return "Open Symbols, choose a symbol from All Symbols, set action, lot size, trade count, and active trades, then save the symbol rules.";
    if (lower.includes("installer") || lower.includes("setup")) return "The ZIP build is portable. The real setup installer needs NSIS, which Electron Builder downloads during packaging when internet access is available.";
    if (lower.includes("trade") || lower.includes("bot")) return "The bot only sends live orders when MT5 is verified and at least one symbol is saved. Stop it from Home with the same activation button.";
    return "I would check MT5 connection first, then saved symbol rules, then logs in Settings > Local Data.";
  }

  async function syncLocalPaths() {
    if (!hasElectronAPI) return;
    const paths = await window.electronAPI.getPaths();
    el('config-path-text').textContent = paths.config;
    el('trades-path-text').textContent = paths.trades;
    el('logs-path-text').textContent = paths.logs;
  }

  async function loadLocalConfig() {
    if (!hasElectronAPI) return;
    const config = await window.electronAPI.loadConfig();
    state.armed = Boolean(config.armed);
    state.activeAsset = config.activeAsset || state.activeAsset;
    state.broker = config.mt5Broker || state.broker;
    state.mt5Login = config.mt5Login || "";
    state.mt5Server = config.mt5Server || brokers[state.broker].servers[0];
    state.mt5Password = config.mt5Password || "";
    state.savedSymbols = config.savedSymbols || {};
    state.customSymbols = config.customSymbols || [];
    state.closeAtProfitTarget = config.closeAtProfitTarget || null;
    state.profileName = config.profileName || state.profileName;
    state.riskPerTrade = Number(config.riskPerTrade || 1);
    state.maxDailyDrawdown = Number(config.maxDailyDrawdown || 5);
    state.profitTarget = Number(config.profitTarget || 1000);
    state.minConfidence = Number(config.confidenceFilter || 90);
    state.microShield = config.microShield !== false;
    state.sounds = config.sounds !== false;
    el('mt5-login-input').value = state.mt5Login;
    el('mt5-password-input').value = state.mt5Password;
    if (state.mt5Login && state.mt5Password && state.mt5Server) {
      state.mt5SessionCredentials = {
        broker: state.broker,
        server: state.mt5Server,
        login: state.mt5Login,
        password: state.mt5Password
      };
    }
  }

  async function saveLocalConfig() {
    if (!hasElectronAPI) return;
    const config = {
      armed: state.armed,
      activeAsset: state.activeAsset,
      riskPerTrade: state.riskPerTrade,
      maxDailyDrawdown: state.maxDailyDrawdown,
      profitTarget: state.profitTarget,
      confidenceFilter: state.minConfidence,
      microShield: state.microShield,
      sounds: state.sounds,
      profileName: state.profileName,
      mt5Broker: state.broker,
      mt5Login: state.mt5Login,
      mt5Server: state.mt5Server,
      mt5Password: state.mt5Password,
      savedSymbols: state.savedSymbols,
      customSymbols: state.customSymbols,
      closeAtProfitTarget: state.closeAtProfitTarget
    };
    await window.electronAPI.saveConfig(config);
  }

  async function loadLocalTrades() {
    if (!hasElectronAPI) return;
    const trades = await window.electronAPI.loadTrades();
    state.netGains = 0;
    state.tradeStats = { total: trades.length, wins: 0, losses: 0 };
    trades.forEach((trade) => {
      const profit = Number(trade.profit || 0);
      state.netGains += profit;
      if (profit > 0) state.tradeStats.wins++;
      if (profit < 0) state.tradeStats.losses++;
    });
    updateMetrics();
  }

  function updateMetrics() {
    const closed = state.tradeStats.wins + state.tradeStats.losses;
    const winRate = closed ? (state.tradeStats.wins / closed) * 100 : 0;
    el('win-rate-val').textContent = `${winRate.toFixed(1)}%`;
    el('total-profit-val').textContent = `${state.netGains >= 0 ? '+' : '-'}$${Math.abs(state.netGains).toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  }

  function appendTerminalLog(source, message) {
    const now = new Date();
    const time = `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}:${String(now.getSeconds()).padStart(2, '0')}`;
    const line = document.createElement('div');
    line.className = "log-line";
    line.textContent = `[${time}] [${source}] ${message}`;
    el('log-console').appendChild(line);
    while (el('log-console').children.length > 80) el('log-console').removeChild(el('log-console').firstChild);
    el('log-console').scrollTop = el('log-console').scrollHeight;
  }

  function showToast(title, message, type = "info") {
    const toast = document.createElement('div');
    toast.className = `toast ${type === "error" ? "toast-strike" : ""}`;
    toast.innerHTML = `<span class="toast-icon">${type === "error" ? "!" : "•"}</span><div class="toast-body"><span class="toast-title">${title}</span><span class="toast-message">${message}</span></div>`;
    el('toast-wrapper').appendChild(toast);
    setTimeout(() => toast.classList.add('show'), 20);
    setTimeout(() => {
      toast.classList.remove('show');
      setTimeout(() => toast.remove(), 400);
    }, 3600);
  }

  function playTone(frequency, duration) {
    if (!state.sounds) return;
    const AudioContext = window.AudioContext || window.webkitAudioContext;
    if (!AudioContext) return;
    const context = new AudioContext();
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    oscillator.frequency.value = frequency;
    oscillator.type = "sine";
    gain.gain.setValueAtTime(0.0001, context.currentTime);
    gain.gain.exponentialRampToValueAtTime(0.08, context.currentTime + 0.02);
    gain.gain.exponentialRampToValueAtTime(0.0001, context.currentTime + duration);
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.start();
    oscillator.stop(context.currentTime + duration);
  }

  function makeOverlayDraggable() {
    const overlay = el('bot-overlay');
    const handle = el('overlay-handle');
    let dragging = false;
    let startX = 0;
    let startY = 0;
    let baseLeft = 0;
    let baseTop = 0;
    handle.addEventListener('pointerdown', (event) => {
      dragging = true;
      startX = event.clientX;
      startY = event.clientY;
      const rect = overlay.getBoundingClientRect();
      baseLeft = rect.left;
      baseTop = rect.top;
      handle.setPointerCapture(event.pointerId);
    });
    handle.addEventListener('pointermove', (event) => {
      if (!dragging) return;
      overlay.style.left = `${baseLeft + event.clientX - startX}px`;
      overlay.style.top = `${baseTop + event.clientY - startY}px`;
      overlay.style.right = "auto";
      overlay.style.bottom = "auto";
    });
    handle.addEventListener('pointerup', () => {
      dragging = false;
    });
    el('overlay-minimize-btn').addEventListener('click', () => overlay.classList.remove('visible'));
  }

  function animate() {
    tickPrice();
    const now = Date.now();
    if (state.mt5Verified && now - state.lastTradePoll > 5000) {
      state.lastTradePoll = now;
      refreshTradeCenter();
    }
    runBotBrain();
    drawChart();
    requestAnimationFrame(animate);
  }

  await syncLocalPaths();
  await loadLocalConfig();
  populateBrokers();
  populateServers();
  await loadChartForSymbol(state.activeAsset);
  renderSymbols();
  syncSettingsForm();
  updateMt5Status();
  await restoreMt5Session();
  await loadLocalTrades();
  setBotArmed(state.armed);
  makeOverlayDraggable();
  resizeCanvas();
  animate();
});
