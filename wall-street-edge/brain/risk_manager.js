const { clamp } = require('./indicators');

function accountTier(balance) {
  if (!Number.isFinite(balance) || balance <= 0) return "UNKNOWN";
  if (balance <= 25) return "MICRO";
  if (balance <= 100) return "SMALL";
  return "STANDARD";
}

function riskProfile({ account, riskPerTrade = 1, symbolConfig = {} }) {
  const balance = Number(account?.balance || account?.equity || 0);
  const tier = accountTier(balance);
  const requestedRisk = Number(riskPerTrade || 1);
  const cappedRisk = tier === "MICRO"
    ? Math.min(requestedRisk, 0.5)
    : tier === "SMALL"
      ? Math.min(requestedRisk, 0.75)
      : Math.min(requestedRisk, 1.5);

  return {
    balance,
    tier,
    riskPercent: clamp(cappedRisk, 0.1, 2),
    maxActiveTrades: tier === "MICRO" ? 1 : Number(symbolConfig.activeTrades || 1),
    minConfidenceBoost: tier === "MICRO" ? 8 : tier === "SMALL" ? 4 : 0,
    reason: tier === "MICRO"
      ? "Micro account protection is active; risk is capped tightly."
      : "Standard risk controls active."
  };
}

module.exports = {
  accountTier,
  riskProfile
};
