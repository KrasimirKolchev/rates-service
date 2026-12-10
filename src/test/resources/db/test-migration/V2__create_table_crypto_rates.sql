CREATE TABLE `crypto_rates` (
    `id`                BIGINT AUTO_INCREMENT PRIMARY KEY,
    `provider`          VARCHAR(20) NOT NULL,
    `base`              VARCHAR(10) NOT NULL,
    `quote`             VARCHAR(10) NOT NULL,
    `price`             DECIMAL(38,18) NOT NULL,
    `updated_at`        DATETIME(6) NOT NULL,
    `currency_state`    VARCHAR(20) NOT NULL
);

CREATE INDEX idx_crypto_provider_state
ON crypto_rates(provider, currency_state);

CREATE INDEX idx_crypto_lookup
ON crypto_rates(provider, base, quote, currency_state, updated_at);