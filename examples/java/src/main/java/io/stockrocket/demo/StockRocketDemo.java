package io.stockrocket.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

public final class StockRocketDemo {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DEFAULT_BASE_URL = "https://stock.opencode.fit";

    private StockRocketDemo() {
    }

    public static void main(String[] args) {
        String mode = args.length > 0 ? args[0].toLowerCase() : "rest";
        if ("help".equals(mode) || "--help".equals(mode) || "-h".equals(mode)) {
            printUsage();
            return;
        }

        Config config;
        try {
            config = Config.fromEnvironment();
        } catch (IllegalArgumentException error) {
            System.err.println(error.getMessage());
            System.err.println("Request a trial key at https://t.me/stockRocketData");
            System.exit(1);
            return;
        }

        try {
            if ("rest".equals(mode)) {
                runRest(config);
            } else if ("ws".equals(mode)) {
                runWebSocket(config);
            } else {
                System.err.println("Unknown mode: " + mode);
                printUsage();
                System.exit(2);
            }
        } catch (Exception error) {
            System.err.println("Request failed: " + error.getMessage());
            System.exit(1);
        }
    }

    private static void runRest(Config config) throws IOException {
        Map<String, String> quoteParams = new LinkedHashMap<String, String>();
        quoteParams.put("asset_type", config.assetType);
        quoteParams.put("country_id", config.countryId);
        quoteParams.put("symbols", config.symbol);
        quoteParams.put("page", "0");
        quoteParams.put("size", "1");

        Map<String, String> klineParams = new LinkedHashMap<String, String>();
        klineParams.put("asset_type", config.assetType);
        klineParams.put("symbol", config.symbol);
        klineParams.put("interval", "15");
        klineParams.put("count", "5");

        System.out.println("== Real-time quote: " + config.symbol + " ==");
        printJson(getJson(config, "/api/market/list", quoteParams));

        System.out.println();
        System.out.println("== Latest 15-minute K-lines: " + config.symbol + " ==");
        printJson(getJson(config, "/api/market/kline", klineParams));
    }

    private static JsonNode getJson(Config config, String path, Map<String, String> params)
            throws IOException {
        String requestUrl = config.baseUrl + path + "?" + encode(params);
        HttpURLConnection connection = (HttpURLConnection) new URL(requestUrl).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("Accept", "application/json");
        connection.setRequestProperty("X-API-Key", config.apiKey);

        int status = connection.getResponseCode();
        InputStream stream = status >= 200 && status < 300
                ? connection.getInputStream()
                : connection.getErrorStream();
        String body = stream == null ? "" : readAll(stream);

        if (status < 200 || status >= 300) {
            String hint = status == 401
                    ? " Check STOCKROCKET_API_KEY and request a valid key from https://t.me/stockRocketData."
                    : "";
            throw new IOException("HTTP " + status + " " + body + hint);
        }
        return JSON.readTree(body);
    }

    private static void runWebSocket(final Config config) throws Exception {
        String wsUrl = toWebSocketUrl(config.baseUrl) + "/ws?" + encode(wsParams(config));
        final CountDownLatch closed = new CountDownLatch(1);
        final ScheduledExecutorService heartbeat = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "stockrocket-heartbeat");
            thread.setDaemon(true);
            return thread;
        });

        System.out.println("Connecting to " + wsUrl);
        WebSocketClient client = new WebSocketClient(URI.create(wsUrl)) {
            @Override
            public void onOpen(ServerHandshake handshake) {
                System.out.println("Connected. Sending authentication...");
                send("key:" + config.apiKey + ":" + config.countryId);
                heartbeat.scheduleAtFixedRate(() -> {
                    if (isOpen()) {
                        send("heartbeat");
                    }
                }, 10, 10, TimeUnit.SECONDS);
            }

            @Override
            public void onMessage(String message) {
                System.out.println(message);
            }

            @Override
            public void onClose(int code, String reason, boolean remote) {
                System.out.println("WebSocket closed: " + code + " " + reason);
                closed.countDown();
            }

            @Override
            public void onError(Exception error) {
                System.err.println("WebSocket error: " + error.getMessage());
                closed.countDown();
            }
        };

        client.setConnectionLostTimeout(30);
        Thread shutdownHook = new Thread(client::close, "stockrocket-shutdown");
        Runtime.getRuntime().addShutdownHook(shutdownHook);

        try {
            client.connectBlocking();
            closed.await();
        } finally {
            heartbeat.shutdownNow();
            client.close();
            try {
                Runtime.getRuntime().removeShutdownHook(shutdownHook);
            } catch (IllegalStateException ignored) {
                // The JVM is already shutting down.
            }
        }
    }

    private static Map<String, String> wsParams(Config config) {
        Map<String, String> params = new ConcurrentHashMap<String, String>();
        params.put("symbols", config.symbol);
        params.put("asset_type", config.assetType);
        return params;
    }

    private static String encode(Map<String, String> params) throws IOException {
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (query.length() > 0) {
                query.append('&');
            }
            query.append(URLEncoder.encode(entry.getKey(), "UTF-8"));
            query.append('=');
            query.append(URLEncoder.encode(entry.getValue(), "UTF-8"));
        }
        return query.toString();
    }

    private static String readAll(InputStream stream) throws IOException {
        StringBuilder body = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                body.append(line).append('\n');
            }
        }
        return body.toString().trim();
    }

    private static void printJson(JsonNode node) throws IOException {
        System.out.println(JSON.writerWithDefaultPrettyPrinter().writeValueAsString(node));
    }

    private static String toWebSocketUrl(String baseUrl) {
        if (baseUrl.startsWith("https://")) {
            return "wss://" + baseUrl.substring("https://".length());
        }
        if (baseUrl.startsWith("http://")) {
            return "ws://" + baseUrl.substring("http://".length());
        }
        return baseUrl;
    }

    private static void printUsage() {
        System.out.println("Usage: StockRocketDemo [rest|ws]");
        System.out.println("Environment: STOCKROCKET_API_KEY, STOCKROCKET_SYMBOL, "
                + "STOCKROCKET_COUNTRY_ID, STOCKROCKET_ASSET_TYPE, STOCKROCKET_BASE_URL");
    }

    private static final class Config {
        private final String apiKey;
        private final String symbol;
        private final String countryId;
        private final String assetType;
        private final String baseUrl;

        private Config(String apiKey, String symbol, String countryId, String assetType,
                String baseUrl) {
            this.apiKey = apiKey;
            this.symbol = symbol;
            this.countryId = countryId;
            this.assetType = assetType;
            this.baseUrl = baseUrl;
        }

        private static Config fromEnvironment() {
            String apiKey = value("STOCKROCKET_API_KEY", "");
            if (apiKey.trim().isEmpty()) {
                throw new IllegalArgumentException("STOCKROCKET_API_KEY is required.");
            }
            String baseUrl = value("STOCKROCKET_BASE_URL", DEFAULT_BASE_URL).replaceAll("/+$", "");
            return new Config(
                    apiKey,
                    value("STOCKROCKET_SYMBOL", "AAPL"),
                    value("STOCKROCKET_COUNTRY_ID", "5"),
                    value("STOCKROCKET_ASSET_TYPE", "stock"),
                    baseUrl);
        }

        private static String value(String name, String fallback) {
            String value = System.getenv(name);
            return value == null || value.trim().isEmpty() ? fallback : value.trim();
        }
    }
}
