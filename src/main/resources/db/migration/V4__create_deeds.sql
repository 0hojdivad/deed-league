-- The deeds component: deeds between two people, the agreement on them, and removal by agreement.
-- Design: docs/intent/deeds/deeds-design.md
-- @spec DEED-REC-001, DEED-REC-004, DEED-FLOW-003, PLAT-MIG-005

CREATE TABLE deeds (
    id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    creator_id       bigint      NOT NULL REFERENCES users (id),
    -- Null while the deed waits on someone not yet on DeedLeague (the invitee).
    other_id         bigint REFERENCES users (id),
    invitee_name     text,
    creator_did_it   boolean     NOT NULL,
    description      text        NOT NULL,
    points           integer     NOT NULL CHECK (points BETWEEN 1 AND 100),
    happened_on      date        NOT NULL,
    status           text        NOT NULL CHECK (status IN ('pending', 'confirmed', 'declined', 'withdrawn', 'removed')),
    -- While pending: the person to act next; null when that is the invitee.
    waiting_on       bigint REFERENCES users (id),
    changes          integer     NOT NULL DEFAULT 0 CHECK (changes BETWEEN 0 AND 3),
    removal_asked_by bigint REFERENCES users (id),
    created_at       timestamptz NOT NULL,
    changed_at       timestamptz NOT NULL,
    decided_at       timestamptz,
    removed_at       timestamptz,
    CHECK (other_id IS NOT NULL OR invitee_name IS NOT NULL),
    CHECK (other_id IS NULL OR other_id <> creator_id)
);
CREATE INDEX deeds_creator ON deeds (creator_id, status);
CREATE INDEX deeds_other ON deeds (other_id, status);

-- Deed invitations carry a deed.
ALTER TABLE invitations ADD CONSTRAINT invitations_deed FOREIGN KEY (deed_id) REFERENCES deeds (id);
