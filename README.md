# MarketLens

[![ci](https://github.com/StoyanMihaylov99/market-lens/actions/workflows/ci.yml/badge.svg)](https://github.com/StoyanMihaylov99/market-lens/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)

AI-assisted stock analysis backend. Give it a ticker; it pulls fundamentals, the two most recent earnings reports and the broader market context, then returns a structured **BUY / HOLD / SELL** view with the reasoning behind it.

> ⚠️ **Disclaimer:** MarketLens is a personal portfolio/educational project, not a commercial product or service, and is
> not affiliated with any market-data or AI provider. Output is **not financial advice**. LLMs can be wrong; never trade
> on this alone.

---

## Table of Contents

- [What it does](#what-it-does)
- [How it works](#how-it-works)
- [Tech stack](#tech-stack)
- [Data sources](#data-sources)
- [Getting started](#getting-started)
- [Configuration](#configuration)
- [API](#api)
- [MCP tools](#mcp-tools)
- [Project structure](#project-structure)
- [Design decisions](#design-decisions)
- [Testing](#testing)
- [CI/CD](#cicd)
- [Roadmap](#roadmap)
- [License](#license)

---

## What it does

For a given ticker (e.g. `AAPL`), MarketLens:

1. **Collects company fundamentals**
   - Earnings (EPS, revenue, net income)
   - Debt (total debt, debt-to-equity, net debt)
   - Free cash flow
   - Valuation (P/E ratio, and optionally P/S, P/B, EV/EBITDA)
2. **Fetches the last two earnings reports** (quarter-over-quarter comparison, beats/misses vs. estimates, notable changes)
3. **Adds market context** (major indices such as S&P 500, Nasdaq, Dow; trend and volatility)
4. **Summarizes everything with an LLM** and returns:
   - a recommendation: `BUY`, `HOLD` or `SELL` (or `INSUFFICIENT_DATA` when too little data could be scored)
   - a confidence level
   - bullish and bearish factors
   - key risks
   - a plain-language summary
5. **Tracks watchlists:** analyses the watched tickers on a schedule and keeps every analysis, so recommendations can
   be followed over time

## How it works

```mermaid
flowchart LR
    Client[Client / curl / UI] -->|GET /api/v1/analysis/AAPL| API[Spring Boot REST API]
    API --> Orchestrator[Analysis Service]
    Orchestrator --> Cache[(Redis cache)]
    Orchestrator --> History[(PostgreSQL<br/>watchlists, history)]
    Schedule[Watchlist schedule] -->|cron| Orchestrator
    Orchestrator --> Provider[Market data provider]
    Provider --> Ext[(External market data APIs)]
    McpClient[MCP client / AI agent] -->|POST /mcp| MCP[MCP tools]
    MCP --> Provider
    MCP --> Metrics
    Orchestrator --> Metrics[Metrics Engine<br/>deterministic Java]
    Metrics --> Rules[Rule-based scoring]
    Orchestrator --> LLM[Spring AI ChatClient]
    Rules --> LLM
    LLM --> Result[Structured Recommendation JSON]
    Result --> Client
```

**Key principle: the LLM never does the math.** Ratios, growth rates and scores are computed in plain Java and verified by unit tests. The LLM receives those finished numbers and is only responsible for interpretation and explanation. This keeps results reproducible and prevents hallucinated figures.

### Request flow

1. Client calls `GET /api/v1/analysis/{ticker}`.
2. Service checks Redis for a fresh cached result.
3. On a miss, the market-data provider fetches fundamentals, the last two earnings reports and index data (in parallel).
4. The metrics engine calculates ratios and a rule-based score.
5. The prompt is assembled from the computed data and sent through Spring AI.
6. The model's response is mapped to a typed Java record (structured output), validated, cached, recorded in the
   analysis history and returned.

The watchlist schedule runs the same steps for every watched ticker (weekdays after the US market close by default).

## Tech stack

| Layer | Technology |
|---|---|
| Language | Java 21+ |
| Framework | Spring Boot |
| AI | Spring AI (`ChatClient`, structured output, tool calling) |
| Tooling protocol | Model Context Protocol (MCP) via Spring AI MCP |
| Cache | Redis |
| Database | PostgreSQL (Spring Data JPA, Flyway migrations) |
| Resilience | Resilience4j (retry, circuit breaker, rate limiter) |
| API docs | springdoc-openapi (Swagger UI) |
| Build | Maven |
| Testing | JUnit 5, Mockito, Testcontainers, WireMock |
| Containers | Docker or Podman (OCI-compliant, works with both) |

## Data sources

The market data provider is hidden behind an interface, so providers can be swapped without touching business logic.

| Data | Candidate providers |
|---|---|
| Fundamentals, ratios, earnings | **Alpha Vantage** (chosen provider); Financial Modeling Prep, Finnhub as alternatives |
| Earnings filings (10-Q / 10-K) | SEC EDGAR (free, official) |
| Index data (S&P 500, Nasdaq, Dow) | **Alpha Vantage** via ETF proxies (`SPY`, `QQQ`, `DIA`); Finnhub, Twelve Data as alternatives |

Most providers have a free tier with tight rate limits. That is exactly why the Redis cache and rate limiter exist. Check each provider's terms before deploying anything publicly.

## Getting started

> **Fastest way to try it:** the [mock stack](#run-with-mock-data-no-api-key-needed) needs no API key, then open
> Swagger UI at `http://localhost:8080/swagger-ui.html`.

### Prerequisites

- Docker **or** Podman (with `compose` support)
- An API key for your chosen market data provider
- An API key for your LLM provider (or a local model via Ollama)
- Optional for local development: JDK 21+ and Maven

### Run with Docker

```bash
git clone https://github.com/StoyanMihaylov99/market-lens.git
cd market-lens

cp .env.example .env
# edit .env and add your API keys

docker compose up --build
```

### Run with Podman

```bash
podman compose up --build
# or: podman-compose up --build
```

The API is then available at `http://localhost:8080` and Swagger UI at `http://localhost:8080/swagger-ui.html`.

### Run the released image

Each version tag publishes an image to GitHub Container Registry (`linux/amd64` and `linux/arm64`):

```bash
docker pull ghcr.io/stoyanmihaylov99/market-lens:0.1.0
docker run --rm -p 8080:8080 --env-file .env ghcr.io/stoyanmihaylov99/market-lens:0.1.0
```

The image needs a PostgreSQL for watchlists and the analysis history (`DB_HOST`, `DB_PORT`, `DB_NAME`,
`DB_USERNAME`, `DB_PASSWORD`; the schema is created at startup). Without a Redis next to it the app runs uncached (see
[Caching](#caching-and-resilience)). For the full stack use `docker compose up` from a checkout.

### Run locally (without containers for the app)

```bash
docker compose up -d redis postgres
./mvnw spring-boot:run
```

### LLM: local or hosted

The analysis endpoint needs an LLM. By default the app uses a local [Ollama](https://ollama.com) model
(`ollama serve`, then `ollama pull llama3.2`); inside Docker it reaches Ollama on the host via
`host.docker.internal`. For Claude, set `LLM_PROVIDER=anthropic`, `LLM_MODEL=claude-opus-5-5` and `LLM_API_KEY` in
`.env`. Claude calls are billed per token. Small local models write weaker text; the number check below keeps them
honest but can make them need several attempts.

### Run with mock data (no API key needed)

Alpha Vantage's free tier allows only 25 requests per day, so for demos and day-to-day work the app can talk to a
[WireMock](https://wiremock.org) container that replays real recorded responses instead:

```bash
docker compose -f compose.yaml -f compose.mock.yaml up --build
# or: podman compose -f compose.yaml -f compose.mock.yaml up --build

curl http://localhost:8080/api/v1/companies/AAPL/fundamentals    # also: PLUG
curl http://localhost:8080/api/v1/market/overview                # SPY only in mock mode
curl http://localhost:8080/api/v1/analysis/AAPL                  # needs an LLM (see above)
```

`compose.mock.yaml` adds the WireMock service and switches the app to the `mock` Spring profile
(`application-mock.yaml`), which points the provider at WireMock with a dummy key — your real key is never used.
Demo data: `AAPL`, `PLUG` (fundamentals, earnings) and `SPY` (index; the mock profile reports only this one); any
other ticker behaves like an unknown one.
Recorded data lives in `src/test/resources/fixtures/alphavantage/`, stub mappings in `wiremock/mappings/`.

> With a real key, an uncached fundamentals call costs 7 Alpha Vantage requests and takes ~84 s, and an uncached
> market overview costs 2 per index (6 for the default three, ~72 s), because the client spaces requests 12 s apart to
> respect the free tier's burst limit. Results are cached in Redis (see [Caching](#caching-and-resilience)), so
> repeating a request within the TTL costs no requests at all; still, the free tier's 25 requests/day cover only about
> two new tickers a day.

### Quick test

```bash
curl http://localhost:8080/api/v1/analysis/AAPL
```

## Configuration

| Variable | Description | Example |
|---|---|---|
| `MARKET_DATA_API_KEY` | Market data provider key | `abc123` |
| `MARKET_DATA_PROVIDER` | Provider implementation to use | `alphavantage` |
| `LLM_PROVIDER` | `ollama` (local, default) or `anthropic` (Claude) | `anthropic` |
| `LLM_MODEL` | Model for that provider; defaults `llama3.2` / `claude-opus-5-5` | `claude-opus-5-5` |
| `LLM_API_KEY` | Anthropic API key (only for `anthropic`) | `sk-ant-...` |
| `OLLAMA_BASE_URL` | Ollama address when the app runs on the host (compose sets the container value) | `http://localhost:11434` |
| `REDIS_HOST` / `REDIS_PORT` | Redis connection | `redis` / `6379` |
| `CACHE_TTL_MINUTES` | Cache lifetime for analysis results (provider data has its own TTLs, see below) | `60` |
| `MCP_SERVER_ENABLED` | Serve the MCP tools at `/mcp` (see [MCP tools](#mcp-tools)) | `true` |
| `DB_HOST` / `DB_PORT` | PostgreSQL connection (compose sets the container values) | `postgres` / `5432` |
| `DB_NAME` / `DB_USERNAME` / `DB_PASSWORD` | Database and credentials; default `marketlens` for all three, change the password outside your machine | `marketlens` |
| `WATCHLIST_SCHEDULE_ENABLED` | Analyse the watched tickers on a schedule (see [Watchlists](#watchlists-and-history)) | `true` |
| `WATCHLIST_SCHEDULE_CRON` | When: Spring cron with seconds | `0 30 17 * * MON-FRI` |
| `WATCHLIST_SCHEDULE_ZONE` | Time zone of the cron expression | `America/New_York` |

Scoring thresholds and rule weights are not secrets and have no env vars; they live under `marketlens.scoring` in
`src/main/resources/scoring.yaml`, imported by `application.yaml` (fractions as decimals: `0.05` = 5%). Any Spring property can still be overridden from the
environment, e.g. `MARKETLENS_SCORING_RECOMMENDATION_BUY=70`. The market overview's indices and trend/volatility
thresholds live under `marketlens.market-context` in `src/main/resources/market-context.yaml`.

### Caching and resilience

Redis caches the provider data and the finished analysis, per ticker (`marketlens.cache.ttl` in `application.yaml`):

| Cache | Key | TTL | Shared by |
|---|---|---|---|
| `fundamentals` | `fundamentals::AAPL` | 24 h | `/analysis`, `/fundamentals` |
| `earnings` | `earnings::AAPL:8` | 24 h | `/analysis`, `/fundamentals` |
| `indices` | `indices::SPY` (one per index) | 15 min | `/analysis` (all tickers), `/market/overview` |
| `analysis` | `analysis::AAPL` | `CACHE_TTL_MINUTES` (60) | `/analysis` |

Only successful results are cached: errors never, and an analysis made without its earnings or with a missing index
not either, so the next request tries again. If Redis is down, every request still works, just uncached (a WARN per
cache miss in the log). If PostgreSQL is down, analyses still work but are not recorded in the history (a WARN each),
and the watchlist and history endpoints answer `503`.

Calls to Alpha Vantage are retried on 5xx, timeouts and connection failures (3 attempts, 2 s / 4 s backoff), never
on rate limits or unknown tickers. After repeated failures a circuit breaker opens for 60 s, and requests fail at once
with `503` instead of waiting for timeouts. The LLM call has its own circuit breaker (`502` while open); retries and
timeouts for the model are the provider client's (`spring.ai.anthropic.max-retries` / `timeout`, `spring.ai.retry.*`
for Ollama). Numbers: `resilience4j.*` in `application.yaml`. State: `/actuator/health` (details in the `local`
profile), `/actuator/circuitbreakers`, `/actuator/retries`, metrics under `/actuator/metrics/resilience4j.*` and
`/actuator/metrics/cache.*`.

## API

### API documentation (OpenAPI)

Interactive documentation with request examples and every error response: **Swagger UI** at
`http://localhost:8080/swagger-ui.html`. The OpenAPI 3.1 document itself is at `/v3/api-docs` (JSON) and
`/v3/api-docs.yaml`, generated from the code by [springdoc-openapi](https://springdoc.org); CI keeps a copy of each
build's document as the `openapi` artifact.

![Swagger UI](docs/images/swagger-ui.png)

The examples in the document are real responses (recorded `AAPL`/`SPY` data), and tests check that they still match the
response records and the error handler. Required and nullable fields follow the Java records, so generated clients get
exact types. To switch the UI or the document off, e.g. on a public deployment: `SPRINGDOC_SWAGGER_UI_ENABLED=false`,
`SPRINGDOC_API_DOCS_ENABLED=false`.

### `GET /api/v1/analysis/{ticker}`

The full analysis. Every number, the score, the confidence and the market labels come from code (identical to
`/fundamentals` and `/market/overview`); the LLM only writes the text fields and may move the rule-based
recommendation by **one step** (BUY ↔ HOLD ↔ SELL), with a `deviationReason`. `INSUFFICIENT_DATA` (too few rules had
data) is never changed. The text is checked in code: wrong recommendation moves and numbers that don't appear in the
data are rejected and the model is asked again (up to 3 attempts), otherwise the call fails with `502`.

```json
{
  "ticker": "AAPL",
  "recommendation": "HOLD",
  "baseRecommendation": "HOLD",
  "deviationReason": null,
  "confidence": "HIGH",
  "score": 63,
  "coverage": 1.0000,
  "metrics": { "priceToEarnings": 38.6537, "netMargin": 0.2760, "revenueGrowthYoY": 0.1172, "…": "…" },
  "earnings": { "epsSurprise": 0.0354, "epsOutcome": "BEAT", "…": "…" },
  "rules": [ { "rule": "valuation", "applied": true, "points": 0, "maxPoints": 10, "rationale": "P/E 38.6537 is above 35" }, "…" ],
  "market": { "overallTrend": "DOWNTREND", "overallVolatility": "MODERATE", "description": "…", "unavailable": [], "asOf": "2026-11-19" },
  "bullishFactors": ["Revenue growth YoY +11.72%", "EPS surprise +3.54% (BEAT)"],
  "bearishFactors": ["P/E ratio is above 35"],
  "risks": ["The P/E ratio is high", "The revenue growth rate may slow down"],
  "marketContext": "The broad market is in a downtrend.",
  "summary": "…",
  "dataAsOf": "2026-11-20T12:00:00Z",
  "generatedAt": "2026-12-03T09:20:00Z",
  "disclaimer": "For information only. … Not financial advice."
}
```

Errors: `400` invalid ticker, `404` unknown ticker, `503` market data unavailable, `502` the LLM failed or never
produced a valid answer, `429` too many refreshes.

Served from the cache for `CACHE_TTL_MINUTES` (default 60). A miss costs the provider requests not already cached
plus one to three LLM calls. `confidence` drops from `HIGH` to `MEDIUM` when no market data was available.

`?refresh=true` writes a new analysis even when one is cached (a new LLM call on the cached provider data) and
replaces the cached one. It is limited to 10 per hour in total (`resilience4j.ratelimiter.instances.analysis-refresh`);
beyond that it answers `429` with `Retry-After`, and the cached analysis is still available without `refresh`.

### Other endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/market/overview` | Index trend and volatility labels, no LLM (see below) |
| `GET` | `/api/v1/companies/{ticker}/fundamentals` | Computed metrics + rule-based score, no LLM (see below) |
| `GET` | `/api/v1/analysis/{ticker}/history` | Stored analyses of the ticker, newest first, see [Watchlists](#watchlists-and-history) |
| `POST`, `GET` | `/api/v1/watchlists` | Create a watchlist / list all |
| `GET`, `DELETE` | `/api/v1/watchlists/{id}` | One watchlist / delete it |
| `PUT`, `DELETE` | `/api/v1/watchlists/{id}/tickers/{ticker}` | Add / remove a ticker |
| `POST` | `/mcp` | MCP endpoint (Streamable HTTP) for MCP clients, see [MCP tools](#mcp-tools) |
| `GET` | `/swagger-ui.html`, `/v3/api-docs` | API documentation, see [above](#api-documentation-openapi) |
| `GET` | `/actuator/health` | Health check (Redis, PostgreSQL and circuit breakers included) |
| `GET` | `/actuator/circuitbreakers`, `/actuator/retries`, `/actuator/metrics` | Resilience and cache state |

### `GET /api/v1/companies/{ticker}/fundamentals`

Deterministic part of the analysis: metrics computed in Java from the latest statements (TTM = last four quarters),
a comparison of the two latest earnings releases, and a 0–100 score from six configurable rules (valuation, leverage,
cash flow, profitability, year-over-year revenue growth, EPS surprise). Ratios and fractions have 4 decimal places; fractions are decimals
(`0.2760` = 27.60%). A metric whose inputs are missing or meaningless (e.g. P/E with losses) is `null`.
A rule without inputs is skipped: it lowers `coverage` and `confidence`, not the score. `LOW` confidence (fewer than half the rules ran) gives `INSUFFICIENT_DATA` instead of a view: missing data is a gap in the source, not a reason to buy or sell.
Quarter-over-quarter figures are shown as reported (they include seasonality); growth is scored year over year.
`notableChanges` lists margin swings, net income sign flips and YoY growth acceleration/deceleration as numbers
(`type`, `previous`, `latest`).

```json
{
  "ticker": "AAPL",
  "metrics": { "priceToEarnings": 38.6537, "debtToEquity": 0.7147, "netMargin": 0.2760, "revenueGrowthYoY": 0.1172, "epsSurprise": 0.0354, "…": "…" },
  "earnings": {
    "latest": { "periodEnd": "2026-09-30", "epsActual": 2.05, "epsEstimate": 1.98, "…": "…" },
    "previous": { "periodEnd": "2026-06-30", "…": "…" },
    "revenueGrowthQoQ": 0.0462, "epsGrowthQoQ": 0.0149, "netIncomeGrowthQoQ": 0.0310,
    "epsSurprise": 0.0354, "revenueSurprise": null, "epsOutcome": "BEAT", "revenueOutcome": "UNKNOWN",
    "notableChanges": []
  },
  "score": { "value": 63, "recommendation": "HOLD", "confidence": "HIGH", "coverage": 1.0000 },
  "rules": [
    { "rule": "valuation", "applied": true, "points": 0, "maxPoints": 10, "rationale": "P/E 38.6537 is above 35" },
    { "rule": "leverage", "applied": true, "points": 7, "maxPoints": 10, "rationale": "Debt-to-equity 0.7147 is at or below 1" },
    { "rule": "growth", "applied": true, "points": 10, "maxPoints": 10, "rationale": "Revenue growth YoY 11.72% is at or above 10.00%" },
    { "rule": "eps-surprise", "applied": true, "points": 7, "maxPoints": 10, "rationale": "EPS surprise 3.54% is a beat (above 2.00%)" }
  ],
  "dataAsOf": "2026-11-20T12:00:00Z",
  "disclaimer": "For information only. … Not financial advice."
}
```

Errors are RFC 9457 `application/problem+json`: `400` invalid ticker, `404` unknown ticker,
`503` market data unavailable or rate limited (with `Retry-After` when known).

### `GET /api/v1/market/overview`

Deterministic labels for the broad market. Indices are configurable; on the Alpha Vantage free tier they are ETF
proxies (`SPY`, `QQQ`, `DIA`), because real index symbols and VIX are premium. Per index:

- **trend**: price vs its 50- and 200-day moving averages. More than 1% above both → `UPTREND`, more than 1% below
  both → `DOWNTREND`, otherwise `SIDEWAYS`.
- **volatility**: annualized standard deviation of the last 20 daily returns. Below 15% → `LOW`, 25% and above →
  `HIGH`, otherwise `MODERATE`.

`overallTrend` is the majority vote, or `SIDEWAYS` when signals are mixed. `overallVolatility` is the median level.
An index that can't be fetched is listed in `unavailable`, and the overview is built from the rest. Only when none is
available does the call fail with `503`.

```json
{
  "indices": [
    { "symbol": "SPY", "name": "S&P 500 (SPY)", "asOf": "2026-11-19", "price": 715.87, "changePercent": -0.0196,
      "fiftyDayAverage": 761.6694, "twoHundredDayAverage": 730.2056,
      "distanceFromFiftyDay": -0.0601, "distanceFromTwoHundredDay": -0.0196,
      "volatility": 0.2345, "trend": "DOWNTREND", "volatilityLevel": "MODERATE" }
  ],
  "unavailable": [],
  "overallTrend": "DOWNTREND",
  "overallVolatility": "MODERATE",
  "description": "The broad market is in a downtrend (1 of 1 index); volatility is moderate.",
  "asOf": "2026-11-19",
  "disclaimer": "For information only. … Not financial advice."
}
```

### Watchlists and history

A watchlist is a named list of tickers. On a schedule (`WATCHLIST_SCHEDULE_CRON`, default weekdays 17:30 New York
time, 90 minutes after the US market close) the app writes a new analysis of every watched ticker and stores it, as it
stores every analysis it generates on request. The history endpoint lists them, so you can see how a recommendation
changed over time.

```bash
# create a list, add tickers (PUT is idempotent: adding a ticker twice changes nothing)
id=$(curl -s -X POST localhost:8080/api/v1/watchlists -H 'Content-Type: application/json' \
  -d '{"name": "Tech"}' | jq -r .id)
curl -s -X PUT localhost:8080/api/v1/watchlists/$id/tickers/AAPL
curl -s -X PUT localhost:8080/api/v1/watchlists/$id/tickers/PLUG

# after a scheduled run (or a request): the stored analyses, newest first
curl -s 'localhost:8080/api/v1/analysis/AAPL/history?limit=10'
```

```json
{
  "ticker": "AAPL",
  "entries": [
    {
      "generatedAt": "2026-11-23T22:31:12Z",
      "trigger": "SCHEDULED",
      "recommendation": "HOLD",
      "baseRecommendation": "HOLD",
      "confidence": "HIGH",
      "score": 63,
      "coverage": 1.0000,
      "price": 349.2100,
      "complete": true,
      "summary": "Apple remains highly profitable and growing after its EPS beat, …",
      "dataAsOf": "2026-11-23T22:30:41Z"
    }
  ],
  "disclaimer": "For information only. … Not financial advice."
}
```

- `trigger` is `SCHEDULED` or `ON_DEMAND` (a request that was not served from the cache, including `refresh=true`).
  Cached answers are not new analyses and are not stored again. A changed recommendation is logged at INFO.
- The scheduled run goes through the tickers one at a time. A ticker that fails (unknown, provider down, the model
  failing) is logged and skipped; the provider's rate limit stops the run, since every further ticker would fail too.
- Mind the quota: an uncached ticker costs 7 Alpha Vantage requests (plus 6 for the indices, shared), so the free tier
  (25 a day) covers about two watched tickers. A watchlist holds at most 25 (`marketlens.watchlist.max-tickers`).
- Tickers are not checked against the provider when added (that would cost requests); an unknown one shows up as a
  failed ticker in the scheduled run's log.
- Deleting a watchlist, or removing a ticker, keeps the history.

## MCP tools

The same deterministic data is available as [Model Context Protocol](https://modelcontextprotocol.io) tools, so an
AI assistant or agent can look companies up itself. The server runs inside the app, on the same port, at
`http://localhost:8080/mcp` (Streamable HTTP transport). Turn it off with `MCP_SERVER_ENABLED=false`.

| Tool | Arguments | Returns |
|---|---|---|
| `get_company_fundamentals` | `ticker` | Computed metrics, rule-based score and every rule's outcome (as `/fundamentals`) |
| `get_recent_earnings` | `ticker` | The latest two earnings releases compared: QoQ growth, EPS/revenue surprise, notable changes |
| `get_market_overview` | — | Index trend and volatility labels (as `/market/overview`) |

No tool calls the LLM: the numbers come from the same code, caches, retries and circuit breaker as the REST endpoints,
and fractions are decimals (`0.04` = 4%), which the tool descriptions tell the model. Failures (invalid or unknown
ticker, provider down or out of quota) come back as tool errors with a short message.

**Connect a client.** Claude Code:

```bash
claude mcp add --transport http market-lens http://localhost:8080/mcp
```

Any client that supports Streamable HTTP takes the URL; the usual JSON config (e.g. a project `.mcp.json`):

```json
{
  "mcpServers": {
    "market-lens": { "type": "http", "url": "http://localhost:8080/mcp" }
  }
}
```

Clients that only start local (stdio) servers can go through a bridge such as `mcp-remote`
(`"command": "npx", "args": ["-y", "mcp-remote", "http://localhost:8080/mcp"]`). To try the tools by hand, run the
MCP Inspector (`npx @modelcontextprotocol/inspector`) and connect it to the URL above. With the
[mock stack](#run-with-mock-data-no-api-key-needed) the tools answer for `AAPL` and `PLUG` without an API key.

Good to know:
- The first call for a ticker makes several provider requests, 12 s apart on the free tier, so it can take a minute
  or more; raise the client's tool timeout if it gives up. Repeat calls are served from the cache.
- Tool calls are limited to 30 per minute in total (`resilience4j.ratelimiter.instances.mcp-tools`): an agent can fan
  out over many tickers, and the provider's free tier allows 25 requests a day.
- There is no authentication, as for the REST API: keep the port private. Browser requests from other origins are
  rejected (`marketlens.mcp.allowed-origins`, default `localhost`/`127.0.0.1` on any port).

## Project structure

```
market-lens/
├── src/main/java/com/service/market_lens/
│   ├── api/            # REST controllers, DTOs, exception handling
│   ├── analysis/       # Orchestration, scoring, prompt building, analysis history
│   ├── watchlist/      # Watchlists and the scheduled analysis
│   ├── marketdata/     # Provider interface + implementations
│   ├── mcp/            # MCP server: tools over the deterministic services
│   ├── ai/             # Spring AI configuration, structured output models
│   ├── cache/          # Redis configuration
│   └── config/         # Properties, resilience config
├── src/main/resources/openapi/examples/   # response examples in the OpenAPI document
├── src/main/resources/db/migration/       # database schema (Flyway)
├── src/test/
├── wiremock/mappings/  # mock mode: Alpha Vantage stubs over the recorded fixtures
├── .github/            # CI workflows, Dependabot
├── Dockerfile
├── compose.yaml        # app + Redis + PostgreSQL (compose.mock.yaml adds WireMock)
├── .env.example
└── README.md
```

## Design decisions

- **Deterministic numbers, LLM narrative.** Metrics and the base score are computed in code; the model explains them. Easier to test, no invented figures.
- **Structured output.** The LLM must return JSON that maps to a Java record. Invalid output is rejected and retried, not passed through.
- **Provider abstraction.** `MarketDataProvider` interface keeps vendors replaceable.
- **MCP for tools.** The deterministic market data is exposed as MCP tools so other MCP clients and agents can reuse it. The analysis LLM doesn't call them: everything it needs is computed before the call and is already in the prompt.
- **Cache first.** Fundamentals change quarterly, so aggressive caching is both cheaper and kinder to free-tier limits.
- **History in PostgreSQL, the cache in Redis.** The analysis history must outlive cache expiry and restarts, and later backtesting queries it; the schema is versioned with Flyway.
- **Multi-stage Docker build, non-root user.** Small image, no secrets baked in, OCI-compatible for Podman rootless.
- **Honest output.** Every response carries a disclaimer, a confidence level and the data timestamp.

## Testing

```bash
./mvnw test      # unit tests, no Docker
./mvnw verify    # + integration tests (*IT: Testcontainers, needs a Docker/Podman socket)
```

- Metrics engine and scoring: pure unit tests, plus golden tests on recorded `AAPL`/`PLUG` data
- Package boundaries: ArchUnit (`ArchitectureTest`)
- Provider clients: in-process WireMock (runs inside the test JVM, no Docker), no real API calls in CI
- LLM layer: mocked `ChatClient`; prompt and output-mapping tests
- Redis and PostgreSQL: Testcontainers. Every test that starts the whole application is an `*IT`, because the
  application needs its database; repositories and the Flyway schema are tested on a real PostgreSQL too
- Watchlists: the scheduled run as a test (a list of three tickers analysed twice, then the history endpoint), plus
  the scheduler alone with the analysis mocked and a fixed clock
- MCP: tool unit tests, plus an MCP client that connects to the running app, lists the tools and calls each one
- API documentation: the generated OpenAPI document (endpoints, error responses, nullability), and its examples
  checked against the response records and the exception handler
- Coverage: JaCoCo over unit and integration tests, report in `target/site/jacoco/`. `verify` fails below 90% lines /
  80% branches overall, or 95% lines / 90% branches in `metrics` and `analysis.scoring` (every number comes from there)
- Real APIs, by hand: `MARKET_DATA_API_KEY=... ./mvnw verify -Psmoke` runs only `*SmokeIT` against the real Alpha
  Vantage (9 requests) and, with `LLM_API_KEY` and `LLM_PROVIDER=anthropic`, the real model
- Demo / manual runs without API keys: see [Run with mock data](#run-with-mock-data-no-api-key-needed)

## CI/CD

GitHub Actions (`.github/workflows/`). PR checks need no secrets and call no real external service, so they also run
for pull requests from forks.

| Workflow | When | What |
|---|---|---|
| `ci` | every PR to `main`, every push to `main` | **build**: `./mvnw verify` (unit + Testcontainers tests, coverage gates); test and coverage reports and the OpenAPI document as artifacts, a coverage table in the run summary. **image**: builds the container image (not pushed), starts the mock stack from it (with Redis and PostgreSQL) and calls the API, watchlists included |
| `codeql` | PRs, pushes to `main`, weekly | GitHub CodeQL security analysis of the Java code (results under Security → Code scanning) |
| `release` | tag `v*` | the full build again, checks that the tag matches the `pom.xml` version, then pushes the image to `ghcr.io/stoyanmihaylov99/market-lens` (`0.1.0`, `0.1`, `latest`; amd64 + arm64) |
| `smoke` | weekly, or by hand | `-Psmoke` against the real Alpha Vantage API (and Claude, if configured) to catch vendor API drift; never blocks a merge. Repository secrets: `MARKET_DATA_API_KEY`, optional `LLM_API_KEY` |

Dependabot opens weekly update PRs for Maven dependencies (Spring Boot, springdoc and Resilience4j grouped, as their
versions go together), GitHub Actions and the Dockerfile's base images.

**Releasing:** set `<version>` in `pom.xml` (e.g. `0.2.0`), merge, then tag that commit: `git tag v0.2.0 && git push
origin v0.2.0`.

## Roadmap

The MVP (`v0.1.0`) is complete: analysis, fundamentals and market endpoints, MCP tools, Redis caching and resilience,
API documentation and CI/CD. Since then: watchlists with scheduled analysis and an analysis history. Next: a small
Angular front end, and backtesting the scoring rules.

## License

MIT. See [LICENSE](LICENSE).