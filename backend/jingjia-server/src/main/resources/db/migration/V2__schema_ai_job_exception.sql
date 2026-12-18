CREATE TABLE t_background_job (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  type                ENUM('QUOTE_ANALYSIS','KNOWLEDGE_INDEX') NOT NULL,
  business_key        VARCHAR(255)    NOT NULL,
  actor_id            BIGINT UNSIGNED NOT NULL,
  resource_id         VARCHAR(64)     NULL,
  payload             JSON            NOT NULL,
  status              ENUM('PENDING','RUNNING','SUCCEEDED','RETRY_WAIT','FAILED') NOT NULL DEFAULT 'PENDING',
  next_run_at         DATETIME(3)     NOT NULL,
  lease_owner         VARCHAR(128)    NULL,
  claim_token         CHAR(36)        NULL,
  lease_until         DATETIME(3)     NULL,
  attempts            TINYINT UNSIGNED NOT NULL DEFAULT 0,
  retry_generation    TINYINT UNSIGNED NOT NULL DEFAULT 1,
  last_error_code     VARCHAR(64)     NULL,
  last_error_message  VARCHAR(500)    NULL,
  last_error_retryable TINYINT(1)     NULL,
  created_at          DATETIME(3)     NOT NULL,
  updated_at          DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_job_business_key (business_key),
  KEY idx_job_poll (status, next_run_at),
  CONSTRAINT fk_job_actor FOREIGN KEY (actor_id) REFERENCES t_user (id),
  CONSTRAINT chk_job_attempts CHECK (attempts <= 100),
  CONSTRAINT chk_job_retry_generation CHECK (retry_generation BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_knowledge_head (
  document_key   VARCHAR(64)     NOT NULL,
  desired_version INT UNSIGNED   NOT NULL,
  active_version INT UNSIGNED    NULL,
  created_at     DATETIME(3)     NOT NULL,
  updated_at     DATETIME(3)     NOT NULL,
  PRIMARY KEY (document_key),
  CONSTRAINT chk_knowledge_head_versions CHECK (desired_version >= 1 AND (active_version IS NULL OR active_version >= 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_knowledge_document (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  document_key         VARCHAR(64)     NOT NULL,
  version              INT UNSIGNED    NOT NULL,
  title                VARCHAR(200)    NOT NULL,
  topic_tags           JSON            NOT NULL,
  source               VARCHAR(200)    NULL,
  content_type         ENUM('application/pdf','text/plain','text/markdown') NOT NULL,
  size_bytes           INT UNSIGNED    NOT NULL,
  file_path            VARCHAR(512)    NOT NULL,
  page_count           INT UNSIGNED    NULL,
  char_count           INT UNSIGNED    NULL,
  index_path           VARCHAR(255)    NULL,
  index_space          VARCHAR(128)    NULL,
  embedding_model      VARCHAR(128)    NULL,
  embedding_dimensions SMALLINT UNSIGNED NULL,
  chunk_strategy       VARCHAR(64)     NULL,
  parsed_page_count    INT UNSIGNED    NULL,
  parsed_char_count    INT UNSIGNED    NULL,
  published            TINYINT(1)      NOT NULL DEFAULT 0,
  stale_reason         ENUM('SUPERSEDED','NO_LONGER_CURRENT','CONTENT_CHANGED','EVIDENCE_VERSION_CHANGED') NULL,
  latest_job_id        BIGINT UNSIGNED NULL,
  created_at           DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_knowledge_doc_version (document_key, version),
  KEY idx_knowledge_doc_job (latest_job_id),
  CONSTRAINT fk_knowledge_doc_head FOREIGN KEY (document_key) REFERENCES t_knowledge_head (document_key),
  CONSTRAINT fk_knowledge_doc_job FOREIGN KEY (latest_job_id) REFERENCES t_background_job (id),
  CONSTRAINT chk_knowledge_doc_size CHECK (size_bytes BETWEEN 1 AND 10485760),
  CONSTRAINT chk_knowledge_doc_version CHECK (version >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_document_chunk (
  id             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  document_id    BIGINT UNSIGNED NOT NULL,
  version        INT UNSIGNED    NOT NULL,
  chunk_key      VARCHAR(64)     NOT NULL,
  source_locator VARCHAR(255)    NOT NULL,
  text_hash      CHAR(64)        NOT NULL,
  text_content   MEDIUMTEXT      NOT NULL,
  created_at     DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_chunk_document_key (document_id, chunk_key),
  CONSTRAINT fk_chunk_document FOREIGN KEY (document_id) REFERENCES t_knowledge_document (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_quote_analysis_result (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  job_id           BIGINT UNSIGNED NOT NULL,
  quote_id         BIGINT UNSIGNED NOT NULL,
  quote_version    SMALLINT UNSIGNED NOT NULL,
  content_hash     CHAR(64)        NOT NULL,
  findings         JSON            NOT NULL,
  missing_evidence JSON            NOT NULL,
  citations        JSON            NOT NULL,
  limitations      JSON            NOT NULL,
  document_versions JSON           NOT NULL,
  analyzed_at      DATETIME(3)     NOT NULL,
  created_at       DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_analysis_job (job_id),
  KEY idx_analysis_quote (quote_id, quote_version),
  CONSTRAINT fk_analysis_job FOREIGN KEY (job_id) REFERENCES t_background_job (id),
  CONSTRAINT fk_analysis_quote FOREIGN KEY (quote_id) REFERENCES t_order_quote (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_ai_call_log (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  scene             ENUM('BOOKING_DRAFT','QUOTE_ANALYSIS','HISTORY_QUESTION','KNOWLEDGE_INDEX') NOT NULL,
  actor_id          BIGINT UNSIGNED NULL,
  order_id          BIGINT UNSIGNED NULL,
  quote_id          BIGINT UNSIGNED NULL,
  input_hash        CHAR(64)        NOT NULL,
  prompt_version    VARCHAR(64)     NOT NULL,
  model_id          VARCHAR(128)    NOT NULL,
  document_versions JSON            NULL,
  outcome           ENUM('SUCCEEDED','FAILED','TIMEOUT','VALIDATION_FAILED') NOT NULL,
  latency_ms        INT UNSIGNED    NULL,
  prompt_tokens     INT UNSIGNED    NULL,
  completion_tokens INT UNSIGNED    NULL,
  total_tokens      INT UNSIGNED    NULL,
  estimated_cost_cny DECIMAL(11,4)  NULL,
  error_code        VARCHAR(64)     NULL,
  created_at        DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  KEY idx_ai_log_scene_time (scene, created_at),
  KEY idx_ai_log_actor_time (actor_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_order_exception (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  type                 ENUM('DEFERRAL_SLOT_CONFLICT','OVER_PLAN_COMPLETION') NOT NULL,
  order_id             BIGINT UNSIGNED NOT NULL,
  request_id           VARCHAR(64)     NOT NULL,
  requested_target_end DATETIME(3)     NULL,
  committed_end        DATETIME(3)     NULL,
  actual_finish        DATETIME(3)     NULL,
  over_plan_minutes    INT UNSIGNED    NULL,
  recorded_at          DATETIME(3)     NOT NULL,
  resolved             TINYINT(1)      NOT NULL DEFAULT 0,
  created_at           DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_exception_dedup (order_id, request_id, type),
  KEY idx_exception_query (resolved, type, recorded_at),
  KEY idx_exception_recorded (recorded_at),
  CONSTRAINT fk_exception_order FOREIGN KEY (order_id) REFERENCES t_service_order (id),
  CONSTRAINT chk_exception_shape CHECK (
    (type = 'DEFERRAL_SLOT_CONFLICT'
      AND requested_target_end IS NOT NULL AND committed_end IS NOT NULL
      AND actual_finish IS NULL AND over_plan_minutes IS NULL)
    OR
    (type = 'OVER_PLAN_COMPLETION'
      AND requested_target_end IS NULL AND actual_finish IS NOT NULL
      AND over_plan_minutes IS NOT NULL AND over_plan_minutes >= 1)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_ai_admission (
  id TINYINT UNSIGNED NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT chk_ai_admission_singleton CHECK (id = 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO t_ai_admission (id) VALUES (1);
