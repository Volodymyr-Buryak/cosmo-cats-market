--liquibase formatted sql

--changeset cosmocats:buyer-identity-primary-key
ALTER TABLE buyer_identities DROP CONSTRAINT buyer_identities_pkey;
ALTER TABLE buyer_identities ADD CONSTRAINT uq_buyer_identity UNIQUE (provider, issuer, subject);
ALTER TABLE buyer_identities DROP CONSTRAINT buyer_identities_buyer_id_key;
ALTER TABLE buyer_identities ADD CONSTRAINT buyer_identities_pkey PRIMARY KEY (buyer_id);
