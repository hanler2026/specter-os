function clamp(value, min, max) {
  return Math.min(max, Math.max(min, value));
}

function average(values) {
  if (!values.length) return 0;
  return values.reduce((sum, value) => sum + value, 0) / values.length;
}

function ema(values, period) {
  if (!values.length) return 0;
  const alpha = 2 / (period + 1);
  return values.reduce((prev, value, index) => index === 0 ? value : value * alpha + prev * (1 - alpha), values[0]);
}

function trueRanges(candles) {
  return candles.slice(1).map((candle, index) => {
    const previousClose = candles[index].close;
    return Math.max(
      candle.high - candle.low,
      Math.abs(candle.high - previousClose),
      Math.abs(candle.low - previousClose)
    );
  });
}

function atr(candles, period = 14) {
  return average(trueRanges(candles).slice(-period));
}

function rsi(closes, period = 14) {
  const sample = closes.slice(-(period + 1));
  if (sample.length < period + 1) return 50;
  let gains = 0;
  let losses = 0;
  for (let i = 1; i < sample.length; i++) {
    const change = sample[i] - sample[i - 1];
    if (change >= 0) gains += change;
    else losses += Math.abs(change);
  }
  if (!losses) return 100;
  const rs = gains / losses;
  return 100 - (100 / (1 + rs));
}

function candleShape(candle) {
  const range = Math.max(candle.high - candle.low, Number.EPSILON);
  const body = Math.abs(candle.close - candle.open);
  const upperWick = candle.high - Math.max(candle.open, candle.close);
  const lowerWick = Math.min(candle.open, candle.close) - candle.low;
  return {
    bullish: candle.close >= candle.open,
    bodyStrength: clamp(body / range, 0, 1),
    upperWickRatio: clamp(upperWick / range, 0, 1),
    lowerWickRatio: clamp(lowerWick / range, 0, 1)
  };
}

function marketStructure(candles) {
  const closes = candles.map((candle) => candle.close);
  const highs = candles.map((candle) => candle.high);
  const lows = candles.map((candle) => candle.low);
  const last = candles[candles.length - 1];
  const previous = candles[candles.length - 2];
  const recentHigh = Math.max(...highs.slice(-16, -1));
  const recentLow = Math.min(...lows.slice(-16, -1));
  const fastEma = ema(closes.slice(-30), 8);
  const slowEma = ema(closes.slice(-40), 21);
  const volatility = atr(candles, 14);
  const shape = candleShape(last);

  return {
    closes,
    highs,
    lows,
    last,
    previous,
    recentHigh,
    recentLow,
    fastEma,
    slowEma,
    atr: volatility,
    rsi: rsi(closes, 14),
    shape,
    trend: fastEma > slowEma ? "UP" : fastEma < slowEma ? "DOWN" : "FLAT"
  };
}

module.exports = {
  average,
  atr,
  candleShape,
  clamp,
  ema,
  marketStructure,
  rsi
};
