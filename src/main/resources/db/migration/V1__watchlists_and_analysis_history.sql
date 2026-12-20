-- Phase 9: watchlists (analysed on a schedule) and the history of every analysis.
-- Flyway owns the schema; Hibernate only validates it (spring.jpa.hibernate.ddl-auto=validate).

create table watchlist (
    id         uuid         primary key,
    name       varchar(100) not null,
    created_at timestamptz  not null
);

create table watchlist_ticker (
    watchlist_id uuid        not null references watchlist (id) on delete cascade,
    ticker       varchar(12) not null,                -- normalised (upper case), marketdata.Tickers format
    added_at     timestamptz not null,
    primary key (watchlist_id, ticker)
);

-- One row per generated analysis, on demand or scheduled (cache hits are not new analyses).
-- Scalar columns for the history endpoint; the computed metrics as JSON for later backtesting (Phase 11).
create table analysis_record (
    id                  bigint generated always as identity primary key,
    ticker              varchar(12)   not null,
    triggered_by        varchar(16)   not null,       -- ON_DEMAND | SCHEDULED
    recommendation      varchar(20)   not null,       -- final (after the model's optional one-step move)
    base_recommendation varchar(20)   not null,       -- from the rule-based score
    confidence          varchar(10)   not null,
    score               integer,                      -- 0-100; null when no scoring rule had data
    coverage            numeric(5, 4) not null,       -- share of scoring rules that had data, 0-1
    price               numeric       not null,       -- share price the metrics were computed with
    complete            boolean       not null,       -- earnings and every index were available
    summary             text          not null,       -- the model's one-paragraph summary
    metrics             jsonb         not null,       -- metrics.ComputedMetrics as the API writes it
    data_as_of          timestamptz   not null,
    generated_at        timestamptz   not null
);

create index analysis_record_ticker_generated_at on analysis_record (ticker, generated_at desc, id desc);
