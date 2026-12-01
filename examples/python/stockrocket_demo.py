#!/usr/bin/env python3

import json
import os
import sys
from typing import Any
from urllib.parse import urlencode

import requests
import websocket

DEFAULT_BASE_URL = "https://stock.opencode.fit"


def value(name: str, fallback: str) -> str:
    return os.getenv(name, fallback).strip() or fallback


def load_config() -> dict[str, str]:
    api_key = os.getenv("STOCKROCKET_API_KEY", "").strip()
    if not api_key:
        raise ValueError(
            "STOCKROCKET_API_KEY is required. "
            "Request a trial key at https://t.me/stockRocketData"
        )
    return {
        "api_key": api_key,
        "symbol": value("STOCKROCKET_SYMBOL", "AAPL"),
        "country_id": value("STOCKROCKET_COUNTRY_ID", "5"),
        "asset_type": value("STOCKROCKET_ASSET_TYPE", "stock"),
        "base_url": value("STOCKROCKET_BASE_URL", DEFAULT_BASE_URL).rstrip("/"),
    }


def get_json(config: dict[str, str], path: str, params: dict[str, str]) -> Any:
    url = f"{config['base_url']}{path}?{urlencode(params)}"
    response = requests.get(
        url,
        headers={
            "Accept": "application/json",
            "X-API-Key": config["api_key"],
        },
        timeout=30,
    )
    if not response.ok:
        hint = (
            " Check STOCKROCKET_API_KEY and request a valid key from "
            "https://t.me/stockRocketData."
            if response.status_code == 401
            else ""
        )
        raise RuntimeError(f"HTTP {response.status_code}: {response.text}{hint}")
    return response.json()


def run_rest(config: dict[str, str]) -> None:
    quote = get_json(
        config,
        "/api/market/list",
        {
            "asset_type": config["asset_type"],
            "country_id": config["country_id"],
            "symbols": config["symbol"],
            "page": "0",
            "size": "1",
        },
    )
    print(f"== Real-time quote: {config['symbol']} ==")
    print(json.dumps(quote, ensure_ascii=False, indent=2))

    kline = get_json(
        config,
        "/api/market/kline",
        {
            "asset_type": config["asset_type"],
            "symbol": config["symbol"],
            "interval": "15",
            "count": "5",
        },
    )
    print(f"\n== Latest 15-minute K-lines: {config['symbol']} ==")
    print(json.dumps(kline, ensure_ascii=False, indent=2))


def run_websocket(config: dict[str, str]) -> None:
    ws_url = config["base_url"].replace("https://", "wss://", 1).replace(
        "http://", "ws://", 1
    )
    ws_url += "/ws?" + urlencode(
        {"symbols": config["symbol"], "asset_type": config["asset_type"]}
    )

    print(f"Connecting to {ws_url}")
    try:
        connection = websocket.create_connection(ws_url, timeout=15)
        print("Connected. Sending authentication...")
        connection.send(f"key:{config['api_key']}:{config['country_id']}")
        connection.settimeout(10)

        while True:
            try:
                message = connection.recv()
                if isinstance(message, bytes):
                    message = message.decode("utf-8", errors="replace")
                if message:
                    print(message)
            except websocket.WebSocketTimeoutException:
                connection.send("heartbeat")
    except KeyboardInterrupt:
        print("\nStopping WebSocket demo.")
    except websocket.WebSocketException as error:
        raise RuntimeError(f"WebSocket failed: {error}") from error
    finally:
        if "connection" in locals():
            connection.close()


def print_usage() -> None:
    print("Usage: python stockrocket_demo.py [rest|ws]")
    print(
        "Environment: STOCKROCKET_API_KEY, STOCKROCKET_SYMBOL, "
        "STOCKROCKET_COUNTRY_ID, STOCKROCKET_ASSET_TYPE, STOCKROCKET_BASE_URL"
    )


def main() -> int:
    mode = sys.argv[1].lower() if len(sys.argv) > 1 else "rest"
    if mode in {"help", "--help", "-h"}:
        print_usage()
        return 0

    try:
        config = load_config()
        if mode == "rest":
            run_rest(config)
        elif mode == "ws":
            run_websocket(config)
        else:
            print(f"Unknown mode: {mode}", file=sys.stderr)
            print_usage()
            return 2
    except (ValueError, RuntimeError, requests.RequestException) as error:
        print(f"Request failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
