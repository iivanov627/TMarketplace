--liquibase formatted sql

--changeset amir:008-pending-registrations
create table pending_registrations
(
    id            uuid primary key      default gen_random_uuid(),
    login         varchar(100) not null unique,
    password_hash text         not null,
    code_hash     varchar(64)  not null,
    expires_at    timestamptz  not null,
    attempts      int          not null default 0,
    last_sent_at  timestamptz  not null default now(),
    created_at    timestamptz  not null default now()
);

create index idx_pending_registrations_expires_at on pending_registrations (expires_at);