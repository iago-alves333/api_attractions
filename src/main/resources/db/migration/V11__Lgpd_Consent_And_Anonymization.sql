ALTER TABLE users
    ADD COLUMN terms_accepted_at   TIMESTAMP,
    ADD COLUMN terms_version       VARCHAR(16),
    ADD COLUMN privacy_accepted_at TIMESTAMP,
    ADD COLUMN anonymized_at       TIMESTAMP;
