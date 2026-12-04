-- One row per person who has ever signed in with Facebook.
-- Migrations are named V<number>__<description>.sql, and every timestamp column is timestamptz.
-- @spec ACCT-USER-006, PLAT-MIG-004, PLAT-MIG-005
CREATE TABLE users (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    facebook_id       text        NOT NULL UNIQUE,
    display_name      text        NOT NULL,
    picture_url       text,
    created_at        timestamptz NOT NULL,
    last_signed_in_at timestamptz NOT NULL
);
