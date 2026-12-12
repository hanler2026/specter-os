function evaluateExit({ position, symbolConfig = {} }) {
  const profit = Number(position?.profit || 0);
  const quickClose = Number(symbolConfig.trailingProfit || 0);
  if (quickClose > 0 && profit >= quickClose) {
    return {
      action: "CLOSE",
      reason: `Floating profit reached the symbol quick-close target of $${quickClose}.`
    };
  }
  return {
    action: "HOLD",
    reason: "No exit rule triggered."
  };
}

module.exports = {
  evaluateExit
};
