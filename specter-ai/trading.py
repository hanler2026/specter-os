"""Wall Street Edge — Black Mamba Trading Suite for Specter OS.

Fuses the user's Wall Street Edge Black Mamba brain:
- Gold Specialist (XAUUSD liquidity sweeps & trend continuation)
- General Symbol Brain (breakout / breakdown / reversal multi-factor scoring)
- Indicators (EMA 8/21, ATR 14, RSI 14, Market Structure, Wick Strength)
- Account Tier Risk Manager (MICRO <=$25, SMALL <=$100, STANDARD)
- Quick-Close Exit Manager & MetaTrader 5 (MT5) Bridge
"""

from __future__ import annotations

import json
import math
import os
import random
import shutil
import subprocess
from pathlib import Path
from typing import Any

BROKERS: dict[str, list[str]] = {
    "Deriv": ["Deriv-Demo", "Deriv-Server", "Deriv-Server-02"],
    "Exness": ["Exness-MT5Trial", "Exness-MT5Real", "Exness-MT5Real2", "Exness-MT5Real7"],
    "XM": ["XMGlobal-MT5", "XMGlobal-MT5 2", "XMGlobal-MT5 3"],
    "IC Markets": ["ICMarketsSC-Demo", "ICMarketsSC-MT5", "ICMarketsSC-MT5-2"],
    "FBS": ["FBS-Demo", "FBS-Real"],
    "Custom": ["Custom-MT5-Server"],
}

INSTRUMENTS: dict[str, dict[str, float]] = {
    "XAUUSD": {"pip_size": 0.1, "pip_value_per_lot": 10.0, "base_price": 2650.0},
    "EURUSD": {"pip_size": 0.0001, "pip_value_per_lot": 10.0, "base_price": 1.0850},
    "GBPUSD": {"pip_size": 0.0001, "pip_value_per_lot": 10.0, "base_price": 1.2680},
    "USDJPY": {"pip_size": 0.01, "pip_value_per_lot": 6.7, "base_price": 152.40},
    "BTCUSD": {"pip_size": 1.0, "pip_value_per_lot": 1.0, "base_price": 95000.0},
    "Volatility 75 Index": {"pip_size": 1.0, "pip_value_per_lot": 1.0, "base_price": 420000.0},
    "Boom 1000 Index": {"pip_size": 1.0, "pip_value_per_lot": 1.0, "base_price": 14200.0},
    "Crash 1000 Index": {"pip_size": 1.0, "pip_value_per_lot": 1.0, "base_price": 6800.0},
}


# ---------------- BLACK MAMBA INDICATORS & RISK ENGINE ----------------
def _clamp(val: float, lo: float, hi: float) -> float:
    return min(hi, max(lo, val))


def _ema(values: list[float], period: int) -> float:
    if not values:
        return 0.0
    alpha = 2.0 / (period + 1)
    prev = values[0]
    for v in values[1:]:
        prev = v * alpha + prev * (1.0 - alpha)
    return prev


def _atr(candles: list[dict[str, float]], period: int = 14) -> float:
    if len(candles) < 2:
        return 0.0
    trs = []
    for i in range(1, len(candles)):
        c, prev_close = candles[i], candles[i - 1]["close"]
        trs.append(max(c["high"] - c["low"], abs(c["high"] - prev_close), abs(c["low"] - prev_close)))
    sample = trs[-period:]
    return sum(sample) / len(sample) if sample else 0.0


def _rsi(closes: list[float], period: int = 14) -> float:
    sample = closes[-(period + 1):]
    if len(sample) < period + 1:
        return 50.0
    gains, losses = 0.0, 0.0
    for i in range(1, len(sample)):
        diff = sample[i] - sample[i - 1]
        if diff >= 0:
            gains += diff
        else:
            losses += abs(diff)
    if losses == 0:
        return 100.0
    rs = gains / losses
    return 100.0 - (100.0 / (1.0 + rs))


def _candle_shape(c: dict[str, float]) -> dict[str, Any]:
    rng = max(c["high"] - c["low"], 1e-9)
    body = abs(c["close"] - c["open"])
    upper = c["high"] - max(c["open"], c["close"])
    lower = min(c["open"], c["close"]) - c["low"]
    return {
        "bullish": c["close"] >= c["open"],
        "bodyStrength": _clamp(body / rng, 0.0, 1.0),
        "upperWickRatio": _clamp(upper / rng, 0.0, 1.0),
        "lowerWickRatio": _clamp(lower / rng, 0.0, 1.0),
    }


def is_gold_symbol(symbol: str = "") -> bool:
    norm = "".join(ch for ch in symbol.upper() if ch.isalnum())
    return "XAUUSD" in norm or "GOLD" in norm


def account_tier(balance: float) -> str:
    if balance <= 0:
        return "UNKNOWN"
    if balance <= 25:
        return "MICRO"
    if balance <= 100:
        return "SMALL"
    return "STANDARD"


def risk_profile(balance: float, risk_per_trade: float = 1.0) -> dict[str, Any]:
    tier = account_tier(balance)
    if tier == "MICRO":
        capped = min(risk_per_trade, 0.5)
        boost = 8
        reason = "Micro account protection is active; risk is capped tightly."
    elif tier == "SMALL":
        capped = min(risk_per_trade, 0.75)
        boost = 4
        reason = "Small account protection is active."
    else:
        capped = min(risk_per_trade, 1.5)
        boost = 0
        reason = "Standard risk controls active."
    return {
        "balance": balance,
        "tier": tier,
        "riskPercent": _clamp(capped, 0.1, 2.0),
        "maxActiveTrades": 1 if tier == "MICRO" else 2,
        "minConfidenceBoost": boost,
        "reason": reason,
    }


def _generate_sample_candles(symbol: str, count: int = 50) -> list[dict[str, float]]:
    meta = INSTRUMENTS.get(symbol, INSTRUMENTS["XAUUSD"])
    price = meta["base_price"]
    step = meta["pip_size"] * 12
    candles = []
    for _ in range(count):
        o = price
        delta = random.uniform(-step, step * 1.15)
        c = o + delta
        h = max(o, c) + random.uniform(0, step * 0.6)
        l = min(o, c) - random.uniform(0, step * 0.6)
        candles.append({"open": round(o, 5), "high": round(h, 5), "low": round(l, 5), "close": round(c, 5)})
        price = c
    return candles


def analyze_black_mamba(
    symbol: str = "XAUUSD",
    candles: list[dict[str, float]] | None = None,
    balance: float = 1000.0,
    risk_per_trade: float = 1.0,
    min_confidence: int = 72,
) -> dict[str, Any]:
    """Run the exact Wall Street Edge Black Mamba Gold/General Brain on candles."""
    simulated = False
    if not candles or len(candles) < 21:
        candles = _generate_sample_candles(symbol, 50)
        simulated = True

    sample = candles[-80:]
    risk = risk_profile(balance, risk_per_trade)
    closes = [c["close"] for c in sample]
    highs = [c["high"] for c in sample]
    lows = [c["low"] for c in sample]
    last, prev = sample[-1], sample[-2]
    recent_high = max(highs[-16:-1])
    recent_low = min(lows[-16:-1])
    fast_ema = _ema(closes[-30:], 8)
    slow_ema = _ema(closes[-40:], 21)
    volatility = _atr(sample, 14)
    rsi_val = _rsi(closes, 14)
    shape = _candle_shape(last)
    trend = "UP" if fast_ema > slow_ema else "DOWN" if fast_ema < slow_ema else "FLAT"

    trade_type = None
    specialist = "GOLD" if is_gold_symbol(symbol) else "GENERAL"

    if specialist == "GOLD":
        impulse = abs(last["close"] - prev["close"]) / volatility if volatility else 0.0
        bull_sweep = prev["low"] <= recent_low and last["close"] > recent_low and shape["lowerWickRatio"] > 0.35
        bear_sweep = prev["high"] >= recent_high and last["close"] < recent_high and shape["upperWickRatio"] > 0.35
        bull_cont = last["close"] > recent_high and fast_ema > slow_ema and rsi_val < 76
        bear_cont = last["close"] < recent_low and fast_ema < slow_ema and rsi_val > 24

        setup = "GOLD_WAIT"
        reason = "Gold specialist found no clean liquidity sweep or continuation setup."
        confidence = 42 + round(shape["bodyStrength"] * 18) + round(min(impulse, 2.0) * 8)

        if bull_sweep or bull_cont:
            trade_type = "BUY"
            setup = "GOLD_SUPPORT_LIQUIDITY_RECLAIM" if bull_sweep else "GOLD_BULL_CONTINUATION"
            reason = (
                "XAUUSD liquidity sweep reclaimed support with a strong lower wick."
                if bull_sweep
                else "XAUUSD continuation broke resistance with trend alignment."
            )
            confidence += 28 if bull_sweep else 24
        elif bear_sweep or bear_cont:
            trade_type = "SELL"
            setup = "GOLD_RESISTANCE_LIQUIDITY_REJECT" if bear_sweep else "GOLD_BEAR_CONTINUATION"
            reason = (
                "XAUUSD liquidity sweep rejected resistance with a strong upper wick."
                if bear_sweep
                else "XAUUSD continuation broke support with trend alignment."
            )
            confidence += 28 if bear_sweep else 24

        if rsi_val > 80 or rsi_val < 20:
            confidence -= 8
    else:
        bull_break = last["close"] > recent_high and fast_ema > slow_ema and last["close"] > prev["close"]
        bear_break = last["close"] < recent_low and fast_ema < slow_ema and last["close"] < prev["close"]
        bull_rev = prev["close"] < recent_low and last["close"] > prev["open"] and shape["lowerWickRatio"] > 0.3
        bear_rev = prev["close"] > recent_high and last["close"] < prev["open"] and shape["upperWickRatio"] > 0.3

        setup = "GENERAL_WAIT"
        reason = "No multi-factor setup passed the general symbol brain."
        confidence = 38 + round(shape["bodyStrength"] * 20)

        if bull_break or bull_rev:
            trade_type = "BUY"
            setup = "BULLISH_BREAKOUT" if bull_break else "BULLISH_REVERSAL"
            reason = "Breakout aligns with the short trend." if bull_break else "Reversal reclaimed recent lows."
            confidence += 25 if bull_break else 18
        elif bear_break or bear_rev:
            trade_type = "SELL"
            setup = "BEARISH_BREAKDOWN" if bear_break else "BEARISH_REVERSAL"
            reason = "Breakdown aligns with the short trend." if bear_break else "Reversal rejected recent highs."
            confidence += 25 if bear_break else 18

        if rsi_val > 78 or rsi_val < 22:
            confidence -= 5

    confidence = int(_clamp(confidence - risk["minConfidenceBoost"], 0, 99))
    approved = bool(trade_type and confidence >= min_confidence + risk["minConfidenceBoost"])

    return {
        "ok": True,
        "engine": "Wall Street Edge — Black Mamba Brain",
        "symbol": symbol,
        "specialist": specialist,
        "simulated_candles": simulated,
        "action": "TRADE" if approved else "WAIT",
        "approved": approved,
        "tradeType": trade_type,
        "setup": setup,
        "confidence": confidence,
        "reason": f"{reason} {risk['reason']}",
        "risk": risk,
        "metrics": {
            "price": round(last["close"], 5),
            "trend": trend,
            "atr": round(volatility, 5),
            "rsi": round(rsi_val, 2),
            "fastEma": round(fast_ema, 5),
            "slowEma": round(slow_ema, 5),
            "recentHigh": round(recent_high, 5),
            "recentLow": round(recent_low, 5),
        },
    }


def _config_file() -> Path:
    base = Path(os.environ.get("APPDATA", Path.home())) if os.name == "nt" else Path.home() / ".config"
    return base / "specter-ai" / "wall_street_edge.json"


def load_trading_state() -> dict[str, Any]:
    path = _config_file()
    default: dict[str, Any] = {
        "engine": "Black Mamba v2",
        "accounts": [],
        "active_account": None,
        "brokers": BROKERS,
        "instruments": list(INSTRUMENTS.keys()),
        "mt5_installed": _find_mt5_terminal() is not None,
    }
    if not path.exists():
        return default
    try:
        saved = json.loads(path.read_text(encoding="utf-8"))
        default["accounts"] = saved.get("accounts", [])
        default["active_account"] = saved.get("active_account")
        return default
    except Exception:
        return default


def save_trading_account(broker: str, server: str, login: str, mode: str = "Demo", label: str = "") -> dict[str, Any]:
    path = _config_file()
    path.parent.mkdir(parents=True, exist_ok=True)
    state = load_trading_state()
    acct = {
        "label": label.strip() or f"{broker} ({mode}) - {login}",
        "broker": broker,
        "server": server,
        "login": login.strip(),
        "mode": mode,
    }
    accounts = [a for a in state["accounts"] if not (a["login"] == acct["login"] and a["server"] == acct["server"])]
    accounts.insert(0, acct)
    data = {"accounts": accounts, "active_account": acct["login"]}
    path.write_text(json.dumps(data, indent=2), encoding="utf-8")
    return {"ok": True, "account": acct, "state": load_trading_state()}


def calculate_position(
    balance: float,
    risk_pct: float,
    entry: float,
    stop_loss: float,
    take_profit: float,
    instrument: str = "XAUUSD",
) -> dict[str, Any]:
    """Compute exact lot size, Black Mamba risk tier, stop-loss pips, take-profit pips, and R:R."""
    meta = INSTRUMENTS.get(instrument, INSTRUMENTS["EURUSD"])
    pip_size = meta["pip_size"]
    pip_val = meta["pip_value_per_lot"]
    rp = risk_profile(balance, risk_pct)
    effective_risk_pct = rp["riskPercent"]

    sl_dist = abs(entry - stop_loss)
    tp_dist = abs(take_profit - entry) if take_profit else 0.0
    sl_pips = sl_dist / pip_size if pip_size else 0.0
    tp_pips = tp_dist / pip_size if pip_size else 0.0

    direction = "BUY (LONG)" if entry > stop_loss else "SELL (SHORT)"
    risk_amount = balance * (effective_risk_pct / 100.0)
    lot_size = (risk_amount / (sl_pips * pip_val)) if (sl_pips > 0 and pip_val > 0) else 0.0
    reward_amount = (tp_pips * pip_val * lot_size) if tp_pips > 0 else 0.0
    rr_ratio = (tp_pips / sl_pips) if sl_pips > 0 else 0.0

    return {
        "ok": True,
        "instrument": instrument,
        "direction": direction,
        "account_tier": rp["tier"],
        "effective_risk_pct": effective_risk_pct,
        "risk_amount": round(risk_amount, 2),
        "reward_amount": round(reward_amount, 2),
        "sl_pips": round(sl_pips, 1),
        "tp_pips": round(tp_pips, 1),
        "recommended_lot": round(max(0.01, lot_size), 2) if lot_size > 0 else 0.0,
        "rr_ratio": f"1 : {round(rr_ratio, 2)}" if rr_ratio > 0 else "N/A",
    }


def _find_mt5_terminal() -> Path | None:
    prefix = Path.home() / ".local" / "share" / "specter-bridge" / "wineprefix"
    candidates = [
        prefix / "drive_c" / "Program Files" / "MetaTrader 5" / "terminal64.exe",
        prefix / "drive_c" / "Program Files (x86)" / "MetaTrader 5" / "terminal.exe",
    ]
    for c in candidates:
        if c.exists():
            return c
    return None


def launch_or_install_mt5() -> dict[str, Any]:
    """Launch MetaTrader 5 if installed, or download & run the official MT5 installer via Wine."""
    wine_bin = shutil.which("wine") or shutil.which("wine64")
    if not wine_bin:
        return {"ok": False, "error": "Wine is required (available on Specter OS Linux)."}
    prefix = Path.home() / ".local" / "share" / "specter-bridge" / "wineprefix"
    prefix.mkdir(parents=True, exist_ok=True)
    env = os.environ.copy()
    env["WINEPREFIX"] = str(prefix)

    terminal = _find_mt5_terminal()
    if terminal:
        subprocess.Popen([wine_bin, str(terminal)], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return {"ok": True, "message": "Launched MetaTrader 5."}

    dl_dir = Path.home() / "Downloads"
    dl_dir.mkdir(parents=True, exist_ok=True)
    installer = dl_dir / "mt5setup.exe"
    if not installer.exists():
        subprocess.run(
            ["curl", "-fsSL", "https://download.mql5.com/cdn/web/metaquotes.software.corp/mt5/mt5setup.exe", "-o", str(installer)],
            timeout=60,
        )
    if installer.exists():
        subprocess.Popen([wine_bin, str(installer)], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return {"ok": True, "message": f"Started MetaTrader 5 installer ({installer.name})."}
    return {"ok": False, "error": "Could not download mt5setup.exe. Check Wi-Fi connection."}
