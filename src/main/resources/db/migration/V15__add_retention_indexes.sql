-- Support the retention job: published outbox rows and notification deliveries are deleted by age.
CREATE INDEX idx_outbox_events_published_at ON outbox_events (published_at) WHERE published_at IS NOT NULL;
CREATE INDEX idx_notification_deliveries_delivered_at ON notification_deliveries (delivered_at);
