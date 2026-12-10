CREATE TABLE `fiat_rates` (
    `id`                BIGINT AUTO_INCREMENT PRIMARY KEY,
    `provider`          VARCHAR(20) NOT NULL,
    `base`              VARCHAR(10) NOT NULL,
    `quote`             VARCHAR(10) NOT NULL,
    `price`             DECIMAL(19,8) NOT NULL,
    `updated_at`        DATETIME(6) NOT NULL,
    `currency_state`    VARCHAR(20) NOT NULL
);

CREATE INDEX idx_fiat_provider_state
ON fiat_rates(provider, currency_state);

CREATE INDEX idx_fiat_lookup
ON fiat_rates(provider, base, quote, currency_state, updated_at);