const { clamp, marketStructure } = require('./indicators');

function analyzeGeneral({ symbol, candles, minConfidence, risk }) {
  const structure = marketStructure(candles);
  const { last, previous, recentHigh, recentLow, fastEma, slowEma, atr, rsi, shape } = structure;
  const bullishBreakout = last.close > recentHigh && fastEma > slowEma && last.close > previous.close;
  const bearishBreakdown = last.close < recentLow && fastEma < slowEma && last.close < previous.close;
  const bullishReversal = previous.close < recentLow && last.close > previous.open && shape.lowerWickRatio > 0.3;
  const bearishReversal = previous.close > recentHigh && last.close < previous.open && shape.upperWickRatio > 0.3;

  let tradeType = null;
  let setup = "GENERAL_WAIT";
  let reason = "No multi-factor setup passed the general symbol brain.";
  let confidence = 38 + Math.round(shape.bodyStrength * 20);

  if (bullishBreakout || bullishReversal) {
    tradeType = "BUY";
    setup = bullishBreakout ? "BULLISH_BREAKOUT" : "BULLISH_REVERSAL";
    reason = bullishBreakout ? "Breakout aligns with the short trend." : "Reversal reclaimed recent lows.";
    confidence += bullishBreakout ? 25 : 18;
  } else if (bearishBreakdown || bearishReversal) {
    tradeType = "SELL";
    setup = bearishBreakdown ? "BEARISH_BREAKDOWN" : "BEARISH_REVERSAL";
    reason = bearishBreakdown ? "Breakdown aligns with the short trend." : "Reversal rejected recent highs.";
    confidence += bearishBreakdown ? 25 : 18;
  }

  if (rsi > 78 || rsi < 22) confidence -= 5;
  confidence = clamp(confidence - risk.minConfidenceBoost, 0, 99);

  return {
    symbol,
    action: tradeType && confidence >= minConfidence + risk.minConfidenceBoost ? "TRADE" : "WAIT",
    confidence,
    tradeType,
    setup,
    reason: `${reason} ${risk.reason}`,
    approved: Boolean(tradeType && confidence >= minConfidence + risk.minConfidenceBoost),
    specialist: "GENERAL",
    metrics: { atr, rsi, fastEma, slowEma, recentHigh, recentLow }
  };
}

module.exports = {
  analyzeGeneral
};
