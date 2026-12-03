-- Apply once before deploying; all existing tokens are invalidated.
ALTER TABLE sys_user ADD COLUMN token_version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE work_order_operation DROP CHECK chk_work_order_operation_type;
ALTER TABLE work_order_operation ADD CONSTRAINT chk_work_order_operation_type
CHECK (operation_type IN ('CREATE','ASSIGN','REASSIGN','ACCEPT','SUBMIT_RESULT','VERIFY_PASS','VERIFY_REJECT','REWORK','CANCEL','REOPEN'));
CREATE TABLE notification_outbox (
 event_id VARCHAR(64) PRIMARY KEY,
 payload LONGTEXT NOT NULL,
 attempts INT NOT NULL DEFAULT 0,
 next_attempt_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 INDEX idx_outbox_due(next_attempt_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE file_upload_cleanup (
 object_key VARCHAR(255) PRIMARY KEY,
 bucket_name VARCHAR(128) NOT NULL,
 cleanup_after DATETIME NOT NULL,
 INDEX idx_cleanup_due(cleanup_after)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
