-- Who did what, when. Append-only: the app never updates or deletes these rows.
CREATE TABLE audit_events (
    id             BIGSERIAL PRIMARY KEY,
    at             TIMESTAMPTZ NOT NULL,
    action         VARCHAR(40) NOT NULL,
    actor_user_id  BIGINT REFERENCES users (id),
    target_user_id BIGINT REFERENCES users (id),
    details        VARCHAR(500)
);

CREATE INDEX audit_events_recent ON audit_events (at DESC, id DESC);
CREATE INDEX audit_events_by_target ON audit_events (target_user_id, at DESC);
