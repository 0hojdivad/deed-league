-- The friends component: friendships, friend requests, invitations, suggestions and Facebook matches.
-- Design: docs/intent/friends/friends-design.md
-- @spec FRND-SHIP-001, FRND-REQ-004, FRND-LINK-003, FRND-DINV-002, FRND-SUGG-006, PLAT-MIG-005

-- One row per friendship, with the smaller user ID first, so a pair appears once.
CREATE TABLE friendships (
    user_a     bigint      NOT NULL REFERENCES users (id),
    user_b     bigint      NOT NULL REFERENCES users (id),
    created_at timestamptz NOT NULL,
    PRIMARY KEY (user_a, user_b),
    CHECK (user_a < user_b)
);
CREATE INDEX friendships_user_b ON friendships (user_b);

CREATE TABLE friend_requests (
    id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    sender_id    bigint      NOT NULL REFERENCES users (id),
    recipient_id bigint      NOT NULL REFERENCES users (id),
    status       text        NOT NULL CHECK (status IN ('pending', 'accepted', 'declined', 'cancelled')),
    sent_at      timestamptz NOT NULL,
    answered_at  timestamptz,
    CHECK (sender_id <> recipient_id)
);
-- At most one pending request between two people, in either direction.
CREATE UNIQUE INDEX friend_requests_one_pending
    ON friend_requests (least(sender_id, recipient_id), greatest(sender_id, recipient_id))
    WHERE status = 'pending';
CREATE INDEX friend_requests_recipient ON friend_requests (recipient_id);
CREATE INDEX friend_requests_sender ON friend_requests (sender_id);

-- Tokens are derived from LINK_SECRET, the ID and the salt; only their SHA-256 hash is stored.
CREATE TABLE invitations (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    token_hash bytea       UNIQUE,
    salt       bytea       NOT NULL,
    inviter_id bigint      NOT NULL REFERENCES users (id),
    kind       text        NOT NULL CHECK (kind IN ('personal', 'deed')),
    deed_id    bigint,
    created_at timestamptz NOT NULL,
    expires_at timestamptz,
    used_by    bigint REFERENCES users (id),
    used_at    timestamptz,
    ended_at   timestamptz,
    CHECK ((kind = 'deed') = (deed_id IS NOT NULL)),
    CHECK ((kind = 'deed') = (expires_at IS NOT NULL))
);
-- One working personal link per person.
CREATE UNIQUE INDEX invitations_one_personal_link ON invitations (inviter_id) WHERE kind = 'personal' AND ended_at IS NULL;
CREATE INDEX invitations_deed ON invitations (deed_id);

CREATE TABLE facebook_friend_matches (
    user_id   bigint      NOT NULL REFERENCES users (id),
    friend_id bigint      NOT NULL REFERENCES users (id),
    found_at  timestamptz NOT NULL,
    PRIMARY KEY (user_id, friend_id)
);

CREATE TABLE dismissed_suggestions (
    user_id      bigint      NOT NULL REFERENCES users (id),
    dismissed_id bigint      NOT NULL REFERENCES users (id),
    dismissed_at timestamptz NOT NULL,
    PRIMARY KEY (user_id, dismissed_id)
);

-- Who removed whom, until the two become friends again.
CREATE TABLE friend_removals (
    remover_id bigint      NOT NULL REFERENCES users (id),
    removed_id bigint      NOT NULL REFERENCES users (id),
    removed_at timestamptz NOT NULL,
    PRIMARY KEY (remover_id, removed_id)
);
