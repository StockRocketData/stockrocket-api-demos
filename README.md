# StockRocket API Demos

Runnable Java, Node.js, Python and Go examples for the [StockRocket Data](https://stock.opencode.fit) market data API.

Each example supports:

- `rest`: query a real-time quote and the latest K-lines.
- `ws`: connect to the WebSocket stream and receive live updates.
- API-key authentication through the `STOCKROCKET_API_KEY` environment variable.
- Configurable symbol, country and asset type.

## Requirements

| Language | Runtime | Dependencies |
| --- | --- | --- |
| Java | JDK 8+ and Maven 3.8+ | Jackson, Java-WebSocket |
| Node.js | Node.js 22+ | None |
| Python | Python 3.9+ | `requests`, `websocket-client` |
| Go | Go 1.22+ | Gorilla WebSocket |

## Configuration

```bash
export STOCKROCKET_API_KEY='YOUR_API_KEY'
export STOCKROCKET_SYMBOL='AAPL'                  # optional, default: AAPL
export STOCKROCKET_COUNTRY_ID='5'                 # optional, US = 5
export STOCKROCKET_ASSET_TYPE='stock'             # stock or crypto
export STOCKROCKET_BASE_URL='https://stock.opencode.fit'  # optional
```

For crypto, set both values together:

```bash
export STOCKROCKET_ASSET_TYPE='crypto'
export STOCKROCKET_SYMBOL='BTCUSDT'
```

Request a trial key through [Telegram](https://t.me/stockRocketData). Never commit an API key to this repository.

## Java

```bash
cd examples/java
mvn -q compile exec:java -Dexec.args="rest"
mvn -q compile exec:java -Dexec.args="ws"
```

## Node.js

```bash
cd examples/node
npm run rest
npm run ws
```

## Python

```bash
cd examples/python
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
python stockrocket_demo.py rest
python stockrocket_demo.py ws
```

## Go

```bash
cd examples/go
go mod download
go run . rest
go run . ws
```

## REST endpoints used

```text
GET /api/market/list
GET /api/market/kline
```

Authentication uses the `X-API-Key` request header. The demos do not put the API key in a URL.

## WebSocket protocol

The demos connect to `wss://stock.opencode.fit/ws`, send the authentication message `key:API_KEY:COUNTRY_ID`, then send `heartbeat` every 10 seconds. Quote updates are printed as they arrive.

Press `Ctrl+C` to stop the WebSocket demo.

## Official links

- Website: https://stock.opencode.fit
- API docs: https://stock.opencode.fit/docs
- OpenAPI: https://stock.opencode.fit/openapi.json
- Service status: https://stock.opencode.fit/health

## Security

- Keep API keys on the server or in local environment variables.
- Do not expose a privileged key in browser code, mobile bundles or public repositories.
- Revoke any key that has been committed, logged or shared publicly.
