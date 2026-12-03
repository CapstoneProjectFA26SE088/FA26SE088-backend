-- P-01: the Java NotificationType also uses SECURITY and ORDER_STATUS.
-- The new CHECK is the union of the original values and those two.

ALTER TABLE notifications DROP CONSTRAINT ck_notifications_type;

ALTER TABLE notifications ADD CONSTRAINT ck_notifications_type CHECK (notification_type IN (
    'ORDER', 'PAYMENT', 'COMMISSION_DEBT', 'MODERATION', 'APPLICATION_REVIEW', 'MARKETPLACE',
    'SCHEDULE_CHANGE', 'COMPLAINT', 'COMMUNITY', 'SYSTEM', 'SECURITY', 'ORDER_STATUS'));
