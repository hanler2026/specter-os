const { analyzeGeneral } = require('./general_brain');
const { analyzeGold, isGoldSymbol } = require('./gold_brain');
const { riskProfile } = require('./risk_manager');

function cleanCandles(candles) {
  return Array.isArray(candles)
    ? candles
        .filter((candle) => Number.isFinite(candle.open) && Number.isFinite(candle.high) && Number.isFinite(candle.low) && Number.isFinite(candle.close))
        .slice(-80)
    : [];
}

function analyzeCandles({ symbol, candles, minConfidence = 90, riskPerTrade = 1, account = null, symbolConfig = {} }) {
  const sample = cleanCandles(candles);
  const risk = riskProfile({ account, riskPerTrade, symbolConfig });

  if (sample.length < 21) {
    return {
      symbol,
      action: "WAIT",
      confidence: 0,
      tradeType: null,
      reason: "Not enough MT5 candle history for the brain to make a responsible decision.",
      setup: "INSUFFICIENT_DATA",
      specialist: isGoldSymbol(symbol) ? "GOLD" : "GENERAL",
      approved: false,
      risk
    };
  }

  const result = isGoldSymbol(symbol)
    ? analyzeGold({ symbol, candles: sample, minConfidence, risk })
    : analyzeGeneral({ symbol, candles: sample, minConfidence, risk });

  return {
    ...result,
    risk
  };
}

module.exports = {
  analyzeCandles,
  isGoldSymbol
};
