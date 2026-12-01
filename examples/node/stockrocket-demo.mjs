#!/usr/bin/env node

const DEFAULT_BASE_URL = 'https://stock.opencode.fit';
const mode = (process.argv[2] || 'rest').toLowerCase();

if (['help', '--help', '-h'].includes(mode)) {
  printUsage();
  process.exit(0);
}

const config = {
  apiKey: process.env.STOCKROCKET_API_KEY?.trim(),
  symbol: process.env.STOCKROCKET_SYMBOL?.trim() || 'AAPL',
  countryId: process.env.STOCKROCKET_COUNTRY_ID?.trim() || '5',
  assetType: process.env.STOCKROCKET_ASSET_TYPE?.trim() || 'stock',
  baseUrl: (process.env.STOCKROCKET_BASE_URL?.trim() || DEFAULT_BASE_URL).replace(/\/+$/, ''),
};

if (!config.apiKey) {
  console.error('STOCKROCKET_API_KEY is required.');
  console.error('Request a trial key at https://t.me/stockRocketData');
  process.exit(1);
}

try {
  if (mode === 'rest') {
    await runRest();
  } else if (mode === 'ws') {
    await runWebSocket();
  } else {
    console.error(`Unknown mode: ${mode}`);
    printUsage();
    process.exitCode = 2;
  }
} catch (error) {
  console.error(`Request failed: ${error.message}`);
  process.exitCode = 1;
}

async function runRest() {
  const quote = await getJson('/api/market/list', {
    asset_type: config.assetType,
    country_id: config.countryId,
    symbols: config.symbol,
    page: '0',
    size: '1',
  });
  console.log(`== Real-time quote: ${config.symbol} ==`);
  console.log(JSON.stringify(quote, null, 2));

  const kline = await getJson('/api/market/kline', {
    asset_type: config.assetType,
    symbol: config.symbol,
    interval: '15',
    count: '5',
  });
  console.log(`\n== Latest 15-minute K-lines: ${config.symbol} ==`);
  console.log(JSON.stringify(kline, null, 2));
}

async function getJson(pathname, params) {
  const url = new URL(pathname, config.baseUrl);
  for (const [key, value] of Object.entries(params)) {
    url.searchParams.set(key, value);
  }

  const response = await fetch(url, {
    headers: {
      Accept: 'application/json',
      'X-API-Key': config.apiKey,
    },
    signal: AbortSignal.timeout(30_000),
  });
  const body = await response.text();

  if (!response.ok) {
    const hint = response.status === 401
      ? ' Check STOCKROCKET_API_KEY and request a valid key from https://t.me/stockRocketData.'
      : '';
    throw new Error(`HTTP ${response.status}: ${body}${hint}`);
  }

  return JSON.parse(body);
}

async function runWebSocket() {
  if (typeof WebSocket !== 'function') {
    throw new Error('This example requires Node.js 22+ with the built-in WebSocket client.');
  }

  const url = new URL('/ws', config.baseUrl);
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:';
  url.searchParams.set('symbols', config.symbol);
  url.searchParams.set('asset_type', config.assetType);

  console.log(`Connecting to ${url}`);
  await new Promise((resolve, reject) => {
    const socket = new WebSocket(url);
    let heartbeat;

    const cleanup = () => {
      clearInterval(heartbeat);
      process.off('SIGINT', onInterrupt);
    };
    const onInterrupt = () => {
      if (socket.readyState === WebSocket.OPEN) {
        socket.close(1000, 'client shutdown');
      }
    };
    process.once('SIGINT', onInterrupt);

    socket.addEventListener('open', () => {
      console.log('Connected. Sending authentication...');
      socket.send(`key:${config.apiKey}:${config.countryId}`);
      heartbeat = setInterval(() => {
        if (socket.readyState === WebSocket.OPEN) {
          socket.send('heartbeat');
        }
      }, 10_000);
    });

    socket.addEventListener('message', (event) => {
      console.log(typeof event.data === 'string' ? event.data : String(event.data));
    });

    socket.addEventListener('close', (event) => {
      cleanup();
      console.log(`WebSocket closed: ${event.code} ${event.reason}`);
      resolve();
    });

    socket.addEventListener('error', () => {
      cleanup();
      reject(new Error('WebSocket connection failed. Check your API key and network access.'));
    });
  });
}

function printUsage() {
  console.log('Usage: node stockrocket-demo.mjs [rest|ws]');
  console.log('Environment: STOCKROCKET_API_KEY, STOCKROCKET_SYMBOL, '
    + 'STOCKROCKET_COUNTRY_ID, STOCKROCKET_ASSET_TYPE, STOCKROCKET_BASE_URL');
}
