-- Who initiated each transaction: the user (API) or an automation rule (Phase 4 engine). Existing rows are USER.
ALTER TABLE transactions ADD COLUMN initiated_by VARCHAR(20) NOT NULL DEFAULT 'USER';
ALTER TABLE transactions ADD COLUMN automation_rule_id UUID;
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_initiated_by CHECK (initiated_by IN ('USER', 'AUTOMATION'));
-- A rule id exactly when an automation initiated it. The FK to the rules table comes with that table (F4-01).
ALTER TABLE transactions ADD CONSTRAINT ck_transactions_automation_has_rule
    CHECK ((initiated_by = 'AUTOMATION') = (automation_rule_id IS NOT NULL));

ALTER TABLE transactions_aud ADD COLUMN initiated_by VARCHAR(20);
ALTER TABLE transactions_aud ADD COLUMN automation_rule_id UUID;
