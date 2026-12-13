-- The achievements component: which achievements each person has earned, and when they saw them.
-- Design: docs/intent/achievements/achievements-design.md
-- @spec ACH-DATA-001, ACH-REC-003, PLAT-MIG-005

-- One row per person per achievement, so it is earned at most once, even by requests at the same moment.
CREATE TABLE achievements (
    user_id   bigint      NOT NULL REFERENCES users (id),
    key       text        NOT NULL,
    earned_at timestamptz NOT NULL,
    seen_at   timestamptz,
    PRIMARY KEY (user_id, key)
);
