CREATE TABLE IF NOT EXISTS orders (
  id          BIGSERIAL PRIMARY KEY,
  order_id    BIGINT NOT NULL UNIQUE,
  customer_id VARCHAR(50) NOT NULL,
  amount      NUMERIC(12,2) NOT NULL,
  status      VARCHAR(20) NOT NULL,
  order_date  DATE NOT NULL,
  created_at  TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

-- Rejets : une ligne par anomalie, rattachée à l'exécution qui l'a produite.
CREATE TABLE IF NOT EXISTS order_rejections (
  id               BIGSERIAL PRIMARY KEY,
  job_execution_id BIGINT NOT NULL,
  line_number      INT,
  order_id         VARCHAR(50),
  raw_line         TEXT,
  reason_code      VARCHAR(40) NOT NULL,
  reason_message   TEXT NOT NULL,
  rejected_at      TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_rejections_exec ON order_rejections(job_execution_id);
