# MarketLens

AI-assisted stock analysis backend. Give it a ticker; it pulls fundamentals, the two most recent earnings reports and the broader market context, then returns a structured **BUY / HOLD / SELL** view with the reasoning behind it.

> ⚠️ **Disclaimer:** MarketLens is a portfolio/educational project. Output is **not financial advice**. LLMs can be wrong; never trade on this alone.

---

## Table of Contents

- [What it does](#what-it-does)
- [How it works](#how-it-works)
- [Tech stack](#tech-stack)
- [Data sources](#data-sources)
- [Getting started](#getting-started)
- [Configuration](#configuration)
- [API](#api)
- [Project structure](#project-structure)
- [Design decisions](#design-decisions)
- [Testing](#testing)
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
   - a recommendation: `BUY`, `HOLD` or `SELL`
   - a confidence level
   - bullish and bearish factors
   - key risks
   - a plain-language summary

## How it works

```mermaid
flowchart LR
    Client[Client / curl / UI] -->|GET /api/v1/analysis/AAPL| API[Spring Boot REST API]
    API --> Orchestrator[Analysis Service]
    Orchestrator --> Cache[(Redis cache)]
    Orchestrator --> MCP[MCP tools: market data]
    MCP --> Ext[(External market data APIs)]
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
3. On a miss, market-data tools fetch fundamentals, the last two earnings reports and index data (in parallel).
4. The metrics engine calculates ratios and a rule-based score.
5. The prompt is assembled from the computed data and sent through Spring AI.
6. The model's response is mapped to a typed Java record (structured output), validated, cached and returned.

## Tech stack

| Layer | Technology |
|---|---|
| Language | Java 21+ |
| Framework | Spring Boot |
| AI | Spring AI (`ChatClient`, structured output, tool calling) |
| Tooling protocol | Model Context Protocol (MCP) via Spring AI MCP |
| Cache | Redis |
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

> ℹ️ The container setup below works today (app + Redis, health check at `/actuator/health`).
> The `/api/v1/...` endpoints and Swagger UI arrive in later phases — see [`context/ROADMAP.md`](context/ROADMAP.md).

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

### Run locally (without containers for the app)

```bash
docker compose up -d redis
./mvnw spring-boot:run
```

### Run with mock data (no API key needed)

Alpha Vantage's free tier allows only 25 requests per day, so for demos and day-to-day work the app can talk to a
[WireMock](https://wiremock.org) container that replays real recorded responses instead:

```bash
docker compose -f compose.yaml -f compose.mock.yaml up --build
# or: podman compose -f compose.yaml -f compose.mock.yaml up --build

curl http://localhost:8080/api/v1/companies/AAPL/fundamentals    # also: PLUG
curl http://localhost:8080/api/v1/market/overview                # SPY only in mock mode
```

`compose.mock.yaml` adds the WireMock service and switches the app to the `mock` Spring profile
(`application-mock.yaml`), which points the provider at WireMock with a dummy key — your real key is never used.
Demo data: `AAPL`, `PLUG` (fundamentals, earnings) and `SPY` (index; the mock profile reports only this one); any
other ticker behaves like an unknown one.
Recorded data lives in `src/test/resources/fixtures/alphavantage/`, stub mappings in `wiremock/mappings/`.

> With a real key, one fundamentals call costs 7 Alpha Vantage requests and takes ~84 s, and one market overview
> costs 2 per index (6 for the default three, ~72 s), because the client spaces requests 12 s apart to respect the
> free tier's burst limit. The free tier's 25 requests/day go fast: caching arrives in Phase 7.

### Quick test

```bash
curl http://localhost:8080/api/v1/analysis/AAPL
```

## Configuration

| Variable | Description | Example |
|---|---|---|
| `MARKET_DATA_API_KEY` | Market data provider key | `abc123` |
| `MARKET_DATA_PROVIDER` | Provider implementation to use | `alphavantage` |
| `LLM_API_KEY` | LLM provider key | `sk-...` |
| `LLM_MODEL` | Model name | `your-model-id` |
| `REDIS_HOST` / `REDIS_PORT` | Redis connection | `redis` / `6379` |
| `CACHE_TTL_MINUTES` | Cache lifetime for analysis results | `60` |

Scoring thresholds and rule weights are not secrets and have no env vars; they live under `marketlens.scoring` in
`src/main/resources/scoring.yaml`, imported by `application.yaml` (fractions as decimals: `0.05` = 5%). Any Spring property can still be overridden from the
environment, e.g. `MARKETLENS_SCORING_RECOMMENDATION_BUY=70`. The market overview's indices and trend/volatility
thresholds live under `marketlens.market-context` in `src/main/resources/market-context.yaml`.

## API

### `GET /api/v1/analysis/{ticker}`

Example response:

```json
{
  "ticker": "AAPL",
  "recommendation": "HOLD",
  "confidence": "MEDIUM",
  "score": 58,
  "metrics": {
    "peRatio": 29.4,
    "debtToEquity": 1.8,
    "freeCashFlow": 98500000000,
    "revenueGrowthQoQ": 0.03,
    "epsSurprise": 0.04
  },
  "bullishFactors": ["Consistent free cash flow", "Earnings beat estimates"],
  "bearishFactors": ["Valuation above sector average"],
  "risks": ["Slowing revenue growth", "Elevated market volatility"],
  "marketContext": "Major indices are in an uptrend with moderate volatility.",
  "summary": "…",
  "generatedAt": "2026-11-12T21:00:00Z",
  "disclaimer": "Not financial advice."
}
```

### Other endpoints

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/v1/market/overview` | Index trend and volatility labels, no LLM (see below) |
| `GET` | `/api/v1/companies/{ticker}/fundamentals` | Computed metrics + rule-based score, no LLM (see below) |
| `GET` | `/actuator/health` | Health check |

### `GET /api/v1/companies/{ticker}/fundamentals`

Deterministic part of the analysis: metrics computed in Java from the latest statements (TTM = last four quarters),
a comparison of the two latest earnings releases, and a 0–100 score from six configurable rules (valuation, leverage,
cash flow, profitability, year-over-year revenue growth, EPS surprise). Ratios and fractions have 4 decimal places; fractions are decimals
(`0.2760` = 27.60%). A metric whose inputs are missing or meaningless (e.g. P/E with losses) is `null`.
A rule without inputs is skipped: it lowers `coverage` and `confidence`, not the score. `LOW` confidence always gives `HOLD`.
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

## Project structure

```
market-lens/
├── src/main/java/com/service/market_lens/
│   ├── api/            # REST controllers, DTOs, exception handling
│   ├── analysis/       # Orchestration, scoring, prompt building
│   ├── marketdata/     # Provider interface + implementations
│   ├── mcp/            # MCP server / tool definitions
│   ├── ai/             # Spring AI configuration, structured output models
│   ├── cache/          # Redis configuration
│   └── config/         # Properties, resilience config
├── src/test/
├── Dockerfile
├── compose.yaml
├── .env.example
└── README.md
```

## Design decisions

- **Deterministic numbers, LLM narrative.** Metrics and the base score are computed in code; the model explains them. Easier to test, no invented figures.
- **Structured output.** The LLM must return JSON that maps to a Java record. Invalid output is rejected and retried, not passed through.
- **Provider abstraction.** `MarketDataProvider` interface keeps vendors replaceable.
- **MCP for tools.** Market data capabilities are exposed as MCP tools so the model can request what it needs and other MCP clients can reuse them.
- **Cache first.** Fundamentals change quarterly, so aggressive caching is both cheaper and kinder to free-tier limits.
- **Multi-stage Docker build, non-root user.** Small image, no secrets baked in, OCI-compatible for Podman rootless.
- **Honest output.** Every response carries a disclaimer, a confidence level and the data timestamp.

## Testing

```bash
./mvnw test      # unit tests
./mvnw verify    # + integration tests (Testcontainers needs Docker/Podman socket)
```

- Metrics engine and scoring: pure unit tests, plus golden tests on recorded `AAPL`/`PLUG` data
- Package boundaries: ArchUnit (`ArchitectureTest`)
- Provider clients: in-process WireMock (runs inside the test JVM, no Docker), no real API calls in CI
- LLM layer: mocked `ChatClient`; prompt and output-mapping tests
- Redis: Testcontainers (`*IT`, needs a Docker/Podman socket)
- Demo / manual runs without API keys: see [Run with mock data](#run-with-mock-data-no-api-key-needed)

## License

MIT. See [LICENSE](LICENSE).