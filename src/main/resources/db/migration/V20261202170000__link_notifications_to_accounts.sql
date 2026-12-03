-- Notices are owned by an account id so that a student's inbox does not depend on an address.
-- The table is created by Hibernate: on a new database it does not exist yet and already gets the
-- columns from the entity, so there is nothing to do here.
IF OBJECT_ID('notification_log', 'U') IS NOT NULL
BEGIN
    IF COL_LENGTH('notification_log', 'recipient_user_id') IS NULL
        ALTER TABLE notification_log ADD recipient_user_id UNIQUEIDENTIFIER NULL;

    IF COL_LENGTH('notification_log', 'dispatch_id') IS NULL
        ALTER TABLE notification_log ADD dispatch_id VARCHAR(64) NULL;

    -- Notice text is Vietnamese. TEXT cannot be altered to NVARCHAR directly, hence two steps.
    -- Characters already stored as '?' cannot be recovered.
    IF EXISTS (SELECT 1 FROM INFORMATION_SCHEMA.COLUMNS
               WHERE TABLE_NAME = 'notification_log' AND COLUMN_NAME = 'message' AND DATA_TYPE = 'text')
    BEGIN
        ALTER TABLE notification_log ALTER COLUMN message VARCHAR(MAX) NULL;
        ALTER TABLE notification_log ALTER COLUMN message NVARCHAR(MAX) NULL;
    END

    -- Separate batches: the new columns are not visible to the statement block that adds them.
    -- Only a historical account id is sufficient to establish ownership of an existing notice.
    EXEC('UPDATE n SET recipient_user_id = u.id
          FROM notification_log n
          JOIN users u ON u.id = TRY_CONVERT(UNIQUEIDENTIFIER, n.recipient)
          WHERE n.recipient_user_id IS NULL AND LEN(n.recipient) = 36');

    IF NOT EXISTS (SELECT 1 FROM sys.indexes
                   WHERE name = 'idx_notification_log_recipient_user'
                     AND object_id = OBJECT_ID('notification_log'))
        EXEC('CREATE INDEX idx_notification_log_recipient_user
              ON notification_log (recipient_user_id, created_at)');
END
