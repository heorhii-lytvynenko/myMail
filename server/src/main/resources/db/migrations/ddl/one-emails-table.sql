--liquibase formatted sql

--changeset mymail:one-emails-table
ALTER TABLE emails ADD COLUMN google_message_id VARCHAR(255);
ALTER TABLE emails ADD COLUMN google_account_id UUID;

UPDATE emails SET google_message_id = g.google_message_id,
                  google_account_id = g.google_account_id,
                  thread_id = g.google_thread_id
FROM google_emails g WHERE g.id = emails.id;

DELETE FROM emails WHERE deleted_at IS NOT NULL OR google_account_id IS NULL;

DROP TRIGGER trg_google_accounts_delete_emails ON google_accounts;
DROP FUNCTION delete_google_account_emails();
DROP TABLE google_emails;

ALTER TABLE emails DROP COLUMN deleted_at;
ALTER TABLE emails DROP COLUMN deleted_by;
ALTER TABLE emails ALTER COLUMN google_message_id SET NOT NULL;
ALTER TABLE emails ALTER COLUMN google_account_id SET NOT NULL;
ALTER TABLE emails ADD CONSTRAINT fk_emails_google_account
    FOREIGN KEY (google_account_id) REFERENCES google_accounts(id) ON DELETE CASCADE;
ALTER TABLE emails ADD CONSTRAINT uq_emails_account_message UNIQUE (google_account_id, google_message_id);
ALTER TABLE emails ADD CONSTRAINT ck_emails_google_message_id_not_blank CHECK (length(btrim(google_message_id)) > 0);

DROP INDEX idx_emails_received_at;
CREATE INDEX idx_emails_account_received_at ON emails(google_account_id, received_at DESC, id DESC);

--changeset mymail:emails-received-at-required
UPDATE emails SET received_at = created_at WHERE received_at IS NULL;
ALTER TABLE emails ALTER COLUMN received_at SET NOT NULL;
