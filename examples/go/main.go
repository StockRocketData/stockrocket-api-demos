package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/http"
	"net/url"
	"os"
	"strings"
	"time"

	"github.com/gorilla/websocket"
)

const defaultBaseURL = "https://stock.opencode.fit"

type config struct {
	apiKey    string
	symbol    string
	countryID string
	assetType string
	baseURL   string
}

func main() {
	mode := "rest"
	if len(os.Args) > 1 {
		mode = strings.ToLower(os.Args[1])
	}
	if mode == "help" || mode == "--help" || mode == "-h" {
		printUsage()
		return
	}

	cfg, err := loadConfig()
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		fmt.Fprintln(os.Stderr, "Request a trial key at https://t.me/stockRocketData")
		os.Exit(1)
	}

	switch mode {
	case "rest":
		err = runREST(cfg)
	case "ws":
		err = runWebSocket(cfg)
	default:
		fmt.Fprintf(os.Stderr, "Unknown mode: %s\n", mode)
		printUsage()
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintf(os.Stderr, "Request failed: %v\n", err)
		os.Exit(1)
	}
}

func loadConfig() (config, error) {
	apiKey := strings.TrimSpace(os.Getenv("STOCKROCKET_API_KEY"))
	if apiKey == "" {
		return config{}, errors.New("STOCKROCKET_API_KEY is required")
	}
	return config{
		apiKey:    apiKey,
		symbol:    envOr("STOCKROCKET_SYMBOL", "AAPL"),
		countryID: envOr("STOCKROCKET_COUNTRY_ID", "5"),
		assetType: envOr("STOCKROCKET_ASSET_TYPE", "stock"),
		baseURL:   strings.TrimRight(envOr("STOCKROCKET_BASE_URL", defaultBaseURL), "/"),
	}, nil
}

func envOr(name, fallback string) string {
	value := strings.TrimSpace(os.Getenv(name))
	if value == "" {
		return fallback
	}
	return value
}

func runREST(cfg config) error {
	quote, err := getJSON(cfg, "/api/market/list", url.Values{
		"asset_type": {cfg.assetType},
		"country_id": {cfg.countryID},
		"symbols":    {cfg.symbol},
		"page":       {"0"},
		"size":       {"1"},
	})
	if err != nil {
		return err
	}
	fmt.Printf("== Real-time quote: %s ==\n%s\n", cfg.symbol, quote)

	kline, err := getJSON(cfg, "/api/market/kline", url.Values{
		"asset_type": {cfg.assetType},
		"symbol":     {cfg.symbol},
		"interval":   {"15"},
		"count":      {"5"},
	})
	if err != nil {
		return err
	}
	fmt.Printf("\n== Latest 15-minute K-lines: %s ==\n%s\n", cfg.symbol, kline)
	return nil
}

func getJSON(cfg config, path string, params url.Values) ([]byte, error) {
	requestURL := cfg.baseURL + path + "?" + params.Encode()
	request, err := http.NewRequest(http.MethodGet, requestURL, nil)
	if err != nil {
		return nil, err
	}
	request.Header.Set("Accept", "application/json")
	request.Header.Set("X-API-Key", cfg.apiKey)

	client := &http.Client{Timeout: 30 * time.Second}
	response, err := client.Do(request)
	if err != nil {
		return nil, err
	}
	defer response.Body.Close()

	body, err := io.ReadAll(response.Body)
	if err != nil {
		return nil, err
	}
	if response.StatusCode < 200 || response.StatusCode >= 300 {
		hint := ""
		if response.StatusCode == http.StatusUnauthorized {
			hint = " Check STOCKROCKET_API_KEY and request a valid key from https://t.me/stockRocketData."
		}
		return nil, fmt.Errorf("HTTP %d: %s%s", response.StatusCode, body, hint)
	}

	var formatted bytes.Buffer
	if err := json.Indent(&formatted, body, "", "  "); err != nil {
		return nil, fmt.Errorf("invalid JSON response: %w", err)
	}
	return formatted.Bytes(), nil
}

func runWebSocket(cfg config) error {
	base, err := url.Parse(cfg.baseURL)
	if err != nil {
		return err
	}
	if base.Scheme == "https" {
		base.Scheme = "wss"
	} else {
		base.Scheme = "ws"
	}
	base.Path = "/ws"
	query := base.Query()
	query.Set("symbols", cfg.symbol)
	query.Set("asset_type", cfg.assetType)
	base.RawQuery = query.Encode()

	fmt.Printf("Connecting to %s\n", base.String())
	connection, response, err := websocket.DefaultDialer.Dial(base.String(), nil)
	if response != nil {
		defer response.Body.Close()
	}
	if err != nil {
		return fmt.Errorf("WebSocket dial failed: %w", err)
	}
	defer connection.Close()

	fmt.Println("Connected. Sending authentication...")
	if err := connection.WriteMessage(
		websocket.TextMessage,
		[]byte(fmt.Sprintf("key:%s:%s", cfg.apiKey, cfg.countryID)),
	); err != nil {
		return err
	}

	ticker := time.NewTicker(10 * time.Second)
	defer ticker.Stop()
	for {
		select {
		case <-ticker.C:
			if err := connection.WriteMessage(websocket.TextMessage, []byte("heartbeat")); err != nil {
				return err
			}
		default:
			if err := connection.SetReadDeadline(time.Now().Add(time.Second)); err != nil {
				return err
			}
			_, message, err := connection.ReadMessage()
			if err != nil {
				var netError net.Error
				if errors.As(err, &netError) && netError.Timeout() {
					continue
				}
				return err
			}
			fmt.Println(string(message))
		}
	}
}

func printUsage() {
	fmt.Println("Usage: go run . [rest|ws]")
	fmt.Println("Environment: STOCKROCKET_API_KEY, STOCKROCKET_SYMBOL, " +
		"STOCKROCKET_COUNTRY_ID, STOCKROCKET_ASSET_TYPE, STOCKROCKET_BASE_URL")
}
