-- SYSTEM actors: which background component acted (e.g. 'automation'). actor_user_id then holds the user on whose
-- behalf it acted, if any.
ALTER TABLE audit_events ADD COLUMN actor_system VARCHAR(50);
ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_actor_type
    CHECK (actor_type IN ('USER', 'SYSTEM', 'ANONYMOUS'));
ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_actor_system
    CHECK ((actor_type = 'SYSTEM') = (actor_system IS NOT NULL));
ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_actor_user
    CHECK (actor_type <> 'USER' OR actor_user_id IS NOT NULL);
ALTER TABLE audit_events ADD CONSTRAINT ck_audit_events_anonymous_has_no_user
    CHECK (actor_type <> 'ANONYMOUS' OR actor_user_id IS NULL);
