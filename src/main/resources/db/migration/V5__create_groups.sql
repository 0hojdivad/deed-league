-- The groups component: friends and spouse groups, invitations, removals, dismissed suggestions and
-- spouse proposals; group links in the friends component's invitations; couple's deeds.
-- Design: docs/intent/groups/groups-design.md
-- @spec GRP-DATA-001, GRP-MAKE-009, GRP-SPOUSE-007, GRP-INV-003, PLAT-MIG-005

CREATE TABLE groups (
    id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    type       text        NOT NULL CHECK (type IN ('friends', 'spouse')),
    -- Friends groups only: spouse groups have no name and no owner.
    name       text,
    owner_id   bigint REFERENCES users (id),
    created_at timestamptz NOT NULL,
    CHECK ((type = 'friends') = (name IS NOT NULL)),
    CHECK ((type = 'friends') = (owner_id IS NOT NULL))
);

CREATE TABLE group_members (
    group_id  bigint      NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id   bigint      NOT NULL REFERENCES users (id),
    joined_at timestamptz NOT NULL,
    -- Whether the group is a spouse group, so the index below allows one spouse group per person.
    spouse    boolean     NOT NULL,
    PRIMARY KEY (group_id, user_id)
);
CREATE UNIQUE INDEX group_members_one_spouse_group ON group_members (user_id) WHERE spouse;
CREATE INDEX group_members_user ON group_members (user_id);

CREATE TABLE group_invitations (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    group_id    bigint      NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    inviter_id  bigint      NOT NULL REFERENCES users (id),
    invited_id  bigint      NOT NULL REFERENCES users (id),
    status      text        NOT NULL CHECK (status IN ('pending', 'accepted', 'declined', 'cancelled')),
    sent_at     timestamptz NOT NULL,
    answered_at timestamptz
);
-- At most one pending invitation per person per group.
CREATE UNIQUE INDEX group_invitations_one_pending ON group_invitations (group_id, invited_id) WHERE status = 'pending';
CREATE INDEX group_invitations_invited ON group_invitations (invited_id, status);

-- Kept until the person rejoins by invitation.
CREATE TABLE group_removals (
    group_id   bigint      NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id    bigint      NOT NULL REFERENCES users (id),
    removed_at timestamptz NOT NULL,
    PRIMARY KEY (group_id, user_id)
);

CREATE TABLE group_dismissed_suggestions (
    group_id     bigint      NOT NULL REFERENCES groups (id) ON DELETE CASCADE,
    user_id      bigint      NOT NULL REFERENCES users (id),
    dismissed_id bigint      NOT NULL REFERENCES users (id),
    dismissed_at timestamptz NOT NULL,
    PRIMARY KEY (group_id, user_id, dismissed_id)
);

CREATE TABLE spouse_proposals (
    id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    proposer_id bigint      NOT NULL REFERENCES users (id),
    partner_id  bigint      NOT NULL REFERENCES users (id),
    status      text        NOT NULL CHECK (status IN ('pending', 'accepted', 'declined', 'cancelled')),
    made_at     timestamptz NOT NULL,
    answered_at timestamptz,
    CHECK (proposer_id <> partner_id)
);
-- One outgoing proposal at a time.
CREATE UNIQUE INDEX spouse_proposals_one_outgoing ON spouse_proposals (proposer_id) WHERE status = 'pending';
CREATE INDEX spouse_proposals_partner ON spouse_proposals (partner_id, status);

-- Group links are invitations of kind 'group'. A deleted group's links are ended first, then lose the group.
ALTER TABLE invitations DROP CONSTRAINT invitations_kind_check;
ALTER TABLE invitations ADD CONSTRAINT invitations_kind_check CHECK (kind IN ('personal', 'deed', 'group'));
ALTER TABLE invitations ADD COLUMN group_id bigint REFERENCES groups (id) ON DELETE SET NULL;
ALTER TABLE invitations ADD CONSTRAINT invitations_group_only_for_group_links CHECK (kind = 'group' OR group_id IS NULL);
CREATE UNIQUE INDEX invitations_one_group_link ON invitations (group_id) WHERE kind = 'group' AND ended_at IS NULL;

-- A deed confirmed while its two people share a spouse group; set on confirmation, never changed.
ALTER TABLE deeds ADD COLUMN couple_deed boolean NOT NULL DEFAULT false;
