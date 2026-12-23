CREATE TABLE IF NOT EXISTS tenants (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(120) NOT NULL,
    daily_limit INT NOT NULL CHECK (daily_limit > 0)
);
CREATE TABLE IF NOT EXISTS api_keys (
    key_hash CHAR(64) PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    role VARCHAR(10) NOT NULL CHECK (role IN ('ADMIN','MEMBER'))
);
CREATE TABLE IF NOT EXISTS daily_usage (
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    usage_date DATE NOT NULL,
    requests INT NOT NULL DEFAULT 0 CHECK (requests >= 0),
    PRIMARY KEY (tenant_id, usage_date)
);
CREATE TABLE IF NOT EXISTS request_history (
    id UUID PRIMARY KEY,
    tenant_id VARCHAR(64) NOT NULL REFERENCES tenants(id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    status VARCHAR(16) NOT NULL,
    model VARCHAR(100) NOT NULL,
    cache_hit BOOLEAN NOT NULL,
    latency_ms BIGINT NOT NULL,
    prompt_chars INT NOT NULL,
    response_chars INT NOT NULL
);
CREATE INDEX IF NOT EXISTS history_tenant_time
    ON request_history(tenant_id, created_at DESC);
