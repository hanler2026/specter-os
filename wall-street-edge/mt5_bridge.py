import json
import sys
from datetime import datetime

try:
    import MetaTrader5 as mt5
except Exception as exc:
    mt5 = None
    IMPORT_ERROR = exc
else:
    IMPORT_ERROR = None


TIMEFRAMES = {
    "M1": lambda: mt5.TIMEFRAME_M1,
    "M5": lambda: mt5.TIMEFRAME_M5,
    "M15": lambda: mt5.TIMEFRAME_M15,
    "M30": lambda: mt5.TIMEFRAME_M30,
    "H1": lambda: mt5.TIMEFRAME_H1,
    "H4": lambda: mt5.TIMEFRAME_H4,
    "D1": lambda: mt5.TIMEFRAME_D1,
}


def connect(credentials):
    if mt5 is None:
        return False, f"MetaTrader5 Python package is not available: {IMPORT_ERROR}"
    try:
        numeric_login = int(credentials.get("login"))
    except (TypeError, ValueError):
        return False, "MT5 login must be numeric."
    ok = mt5.initialize(
        login=numeric_login,
        server=credentials.get("server"),
        password=credentials.get("password"),
        path=credentials.get("terminalPath") or None,
        timeout=10000,
    )
    if not ok:
        return False, mt5.last_error()
    return True, None


def as_dict(value):
    if value is None:
        return None
    if hasattr(value, "_asdict"):
        data = value._asdict()
        return {k: normalize(v) for k, v in data.items()}
    return value


def normalize(value):
    if isinstance(value, datetime):
        return value.isoformat()
    return value


def ensure_symbol(symbol):
    if not symbol:
        return False, "Symbol is required."
    info = mt5.symbol_info(symbol)
    if info is None:
        return False, f"Symbol {symbol} was not found in MT5 Market Watch."
    if not info.visible and not mt5.symbol_select(symbol, True):
        return False, f"Symbol {symbol} could not be selected in MT5."
    return True, None


def account_info():
    account = mt5.account_info()
    if account is None:
        return {"status": "error", "message": f"Unable to read account info: {mt5.last_error()}"}
    return {"status": "success", "account": as_dict(account)}


def positions(symbol=None):
    rows = mt5.positions_get(symbol=symbol) if symbol else mt5.positions_get()
    if rows is None:
        return {"status": "error", "message": f"Unable to read positions: {mt5.last_error()}"}
    return {"status": "success", "positions": [as_dict(row) for row in rows]}


def rates(symbol, timeframe="M1", count=120):
    ok, error = ensure_symbol(symbol)
    if not ok:
        return {"status": "error", "message": error}
    timeframe_value = TIMEFRAMES.get(timeframe, TIMEFRAMES["M1"])()
    rows = mt5.copy_rates_from_pos(symbol, timeframe_value, 0, int(count or 120))
    if rows is None:
        return {"status": "error", "message": f"Unable to read rates for {symbol}: {mt5.last_error()}"}
    candles = []
    for row in rows:
        candles.append({
            "time": int(row["time"]),
            "open": float(row["open"]),
            "high": float(row["high"]),
            "low": float(row["low"]),
            "close": float(row["close"]),
            "tick_volume": int(row["tick_volume"]),
            "spread": int(row["spread"]),
            "real_volume": int(row["real_volume"]),
        })
    tick = mt5.symbol_info_tick(symbol)
    info = mt5.symbol_info(symbol)
    return {
        "status": "success",
        "symbol": symbol,
        "timeframe": timeframe,
        "candles": candles,
        "tick": as_dict(tick),
        "symbol_info": as_dict(info),
    }


def send_order(order):
    symbol = order.get("symbol")
    ok, error = ensure_symbol(symbol)
    if not ok:
        return {"status": "error", "message": error}

    tick = mt5.symbol_info_tick(symbol)
    if tick is None:
        return {"status": "error", "message": f"No live tick available for {symbol}."}

    trade_type = order.get("type")
    order_type = mt5.ORDER_TYPE_BUY if trade_type == "BUY" else mt5.ORDER_TYPE_SELL
    volume = float(order.get("volume") or 0)
    if volume <= 0:
        return {"status": "error", "message": "Order volume must be greater than zero."}

    price = tick.ask if order_type == mt5.ORDER_TYPE_BUY else tick.bid
    request = {
        "action": mt5.TRADE_ACTION_DEAL,
        "symbol": symbol,
        "volume": volume,
        "type": order_type,
        "price": price,
        "deviation": int(order.get("deviation") or 20),
        "magic": int(order.get("magic") or 123456),
        "comment": order.get("comment", "WallStreetEdge"),
        "type_time": mt5.ORDER_TIME_GTC,
        "type_filling": mt5.ORDER_FILLING_IOC,
    }
    if order.get("sl"):
        request["sl"] = float(order["sl"])
    if order.get("tp"):
        request["tp"] = float(order["tp"])

    result = mt5.order_send(request)
    if result is None:
        return {"status": "error", "message": f"order_send returned no result: {mt5.last_error()}"}
    if result.retcode != mt5.TRADE_RETCODE_DONE:
        return {"status": "error", "message": f"Order failed with retcode {result.retcode}", "retcode": result.retcode}
    return {"status": "success", "order_ticket": result.order, "deal": result.deal, "price": result.price, "volume": result.volume}


def close_position(position):
    ticket = int(position.get("ticket"))
    volume = float(position.get("volume"))
    symbol = position.get("symbol")
    position_type = int(position.get("type"))
    ok, error = ensure_symbol(symbol)
    if not ok:
        return {"status": "error", "message": error, "ticket": ticket}
    tick = mt5.symbol_info_tick(symbol)
    if tick is None:
        return {"status": "error", "message": f"No tick available for {symbol}.", "ticket": ticket}

    close_type = mt5.ORDER_TYPE_SELL if position_type == mt5.POSITION_TYPE_BUY else mt5.ORDER_TYPE_BUY
    price = tick.bid if position_type == mt5.POSITION_TYPE_BUY else tick.ask
    request = {
        "action": mt5.TRADE_ACTION_DEAL,
        "position": ticket,
        "symbol": symbol,
        "volume": volume,
        "type": close_type,
        "price": price,
        "deviation": 20,
        "magic": 123456,
        "comment": "WallStreetEdge close",
        "type_time": mt5.ORDER_TIME_GTC,
        "type_filling": mt5.ORDER_FILLING_IOC,
    }
    result = mt5.order_send(request)
    if result is None:
        return {"status": "error", "message": f"Close returned no result: {mt5.last_error()}", "ticket": ticket}
    if result.retcode != mt5.TRADE_RETCODE_DONE:
        return {"status": "error", "message": f"Close failed with retcode {result.retcode}", "retcode": result.retcode, "ticket": ticket}
    return {"status": "success", "ticket": ticket, "deal": result.deal, "price": result.price}


def close_positions(mode="all", profit_target=None):
    rows = mt5.positions_get()
    if rows is None:
        return {"status": "error", "message": f"Unable to read positions: {mt5.last_error()}"}
    selected = [as_dict(row) for row in rows]
    total_profit = sum(float(row.get("profit") or 0) for row in selected)
    if mode == "profitable":
        selected = [row for row in selected if float(row.get("profit") or 0) > 0]
    if mode == "profit_target" and total_profit < float(profit_target or 0):
        return {"status": "waiting", "message": "Profit target not reached.", "total_profit": total_profit, "closed": []}
    results = [close_position(row) for row in selected]
    return {"status": "success", "total_profit": total_profit, "closed": results}


def close_ticket(ticket):
    rows = mt5.positions_get(ticket=int(ticket))
    if rows is None or len(rows) == 0:
        return {"status": "error", "message": f"Position ticket {ticket} was not found."}
    return close_position(as_dict(rows[0]))


def main():
    try:
        data = json.loads(sys.stdin.read())
    except Exception as exc:
        print(json.dumps({"status": "error", "message": f"Invalid bridge payload: {exc}"}))
        return

    action = data.get("action", "order")
    credentials = data.get("credentials")
    if not credentials:
        print(json.dumps({"status": "error", "message": "Missing MT5 credentials."}))
        return

    success, error = connect(credentials)
    if not success:
        print(json.dumps({"status": "error", "message": f"MT5 connection failed: {error}"}))
        return

    try:
        if action == "connection_test":
            result = account_info()
            if result.get("status") == "success":
                result["message"] = "MT5 connection verified."
        elif action == "account_info":
            result = account_info()
        elif action == "positions":
            result = positions(data.get("symbol"))
        elif action == "rates":
            result = rates(data.get("symbol"), data.get("timeframe", "M1"), data.get("count", 120))
        elif action == "close_all":
            result = close_positions("all")
        elif action == "close_profitable":
            result = close_positions("profitable")
        elif action == "close_profit_target":
            result = close_positions("profit_target", data.get("profitTarget"))
        elif action == "close_ticket":
            result = close_ticket(data.get("ticket"))
        elif action == "order":
            result = send_order(data.get("order") or {})
        else:
            result = {"status": "error", "message": f"Unsupported action: {action}"}
    finally:
        mt5.shutdown()

    print(json.dumps(result, default=str))


if __name__ == "__main__":
    main()
