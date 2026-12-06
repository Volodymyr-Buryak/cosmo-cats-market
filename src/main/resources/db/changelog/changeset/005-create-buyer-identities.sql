--liquibase formatted sql

--changeset cosmocats:create-buyer-identities
CREATE TABLE buyer_identities
(
    provider VARCHAR(16) NOT NULL,
    issuer   TEXT        NOT NULL,
    subject  TEXT        NOT NULL,
    buyer_id UUID        NOT NULL UNIQUE,

    PRIMARY KEY (provider, issuer, subject),
    CONSTRAINT chk_buyer_identity_provider CHECK (provider IN ('GITHUB', 'JWT')),
    CONSTRAINT chk_buyer_identity_issuer CHECK (length(trim(issuer)) > 0),
    CONSTRAINT chk_buyer_identity_subject CHECK (length(trim(subject)) > 0)
);
