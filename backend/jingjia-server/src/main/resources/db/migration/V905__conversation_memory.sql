CREATE TABLE spring_ai_chat_memory (
  conversation_id VARCHAR(64)  NOT NULL,
  content         LONGTEXT     NOT NULL,
  type            ENUM('USER','ASSISTANT','SYSTEM','TOOL') NOT NULL,
  `timestamp`     DATETIME(3)  NOT NULL,
  sequence_id     BIGINT       NOT NULL,
  PRIMARY KEY (conversation_id, sequence_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_ai_conversation (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  public_id   CHAR(36)        NOT NULL,
  actor_id    BIGINT UNSIGNED NOT NULL,
  facts       JSON            NOT NULL,
  revision    INT UNSIGNED    NOT NULL DEFAULT 0,
  claim_token CHAR(36)        NULL,
  lease_until DATETIME(3)     NULL,
  deleted     TINYINT(1)      NOT NULL DEFAULT 0,
  created_at  DATETIME(3)     NOT NULL,
  updated_at  DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_conversation_public_id (public_id),
  KEY idx_conversation_actor (actor_id, deleted, updated_at),
  CONSTRAINT fk_conversation_actor FOREIGN KEY (actor_id) REFERENCES t_user (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE t_ai_conversation_turn (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  conversation_id BIGINT UNSIGNED NOT NULL,
  request_key   VARCHAR(64)     NOT NULL,
  request_hash  CHAR(64)        NOT NULL,
  message_text  VARCHAR(2000)   NOT NULL,
  status        ENUM('RUNNING','SUCCEEDED','FAILED') NOT NULL,
  attempts      TINYINT UNSIGNED NOT NULL DEFAULT 0,
  response_json JSON            NULL,
  error_code    VARCHAR(64)     NULL,
  created_at    DATETIME(3)     NOT NULL,
  updated_at    DATETIME(3)     NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_turn_request (conversation_id, request_key),
  KEY idx_turn_conversation (conversation_id, id),
  CONSTRAINT fk_turn_conversation FOREIGN KEY (conversation_id) REFERENCES t_ai_conversation (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
