const { clamp, marketStructure } = require('./indicators');

function isGoldSymbol(symbol = "") {
  const normalized = symbol.toUpperCase().replace(/[^A-Z0-9]/g, "");
  return normalized.includes("XAUUSD") || normalized.includes("GOLD");
}

function analyzeGold({ symbol, candles, minConfidence, risk }) {
  const structure = marketStructure(candles);
  const { last, previous, recentHigh, recentLow, fastEma, slowEma, atr, rsi, shape } = structure;
  const impulse = atr ? Math.abs(last.close - previous.close) / atr : 0;
  const bullishSweep = previous.low <= recentLow && last.close > recentLow && shape.lowerWickRatio > 0.35;
  const bearishSweep = previous.high >= recentHigh && last.close < recentHigh && shape.upperWickRatio > 0.35;
  const bullishContinuation = last.close > recentHigh && fastEma > slowEma && rsi < 76;
  const bearishContinuation = last.close < recentLow && fastEma < slowEma && rsi > 24;

  let tradeType = null;
  let setup = "GOLD_WAIT";
  let reason = "Gold specialist found no clean liquidity sweep or continuation setup.";
  let confidence = 42 + Math.round(shape.bodyStrength * 18) + Math.round(Math.min(impulse, 2) * 8);

  if (bullishSweep || bullishContinuation) {
    tradeType = "BUY";
    setup = bullishSweep ? "GOLD_SUPPORT_LIQUIDITY_RECLAIM" : "GOLD_BULL_CONTINUATION";
    reason = bullishSweep
      ? "XAUUSD liquidity sweep reclaimed support with a strong lower wick."
      : "XAUUSD continuation broke resistance with trend alignment.";
    confidence += bullishSweep ? 28 : 24;
  } else if (bearishSweep || bearishContinuation) {
    tradeType = "SELL";
    setup = bearishSweep ? "GOLD_RESISTANCE_LIQUIDITY_REJECT" : "GOLD_BEAR_CONTINUATION";
    reason = bearishSweep
      ? "XAUUSD liquidity sweep rejected resistance with a strong upper wick."
      : "XAUUSD continuation broke support with trend alignment.";
    confidence += bearishSweep ? 28 : 24;
  }

  if (rsi > 80 || rsi < 20) confidence -= 8;
  confidence = clamp(confidence - risk.minConfidenceBoost, 0, 99);

  return {
    symbol,
    action: tradeType && confidence >= minConfidence + risk.minConfidenceBoost ? "TRADE" : "WAIT",
    confidence,
    tradeType,
    setup,
    reason: `${reason} ${risk.reason}`,
    approved: Boolean(tradeType && confidence >= minConfidence + risk.minConfidenceBoost),
    specialist: "GOLD",
    metrics: { atr, rsi, fastEma, slowEma, recentHigh, recentLow, impulse }
  };
}

module.exports = {
  analyzeGold,
  isGoldSymbol
};
