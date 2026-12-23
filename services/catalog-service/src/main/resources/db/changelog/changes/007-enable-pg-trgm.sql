--liquibase formatted sql
--changeset catalog:007-enable-pg-trgm
CREATE EXTENSION IF NOT EXISTS pg_trgm;
