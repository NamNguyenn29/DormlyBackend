CREATE TABLE incident_notices (
    id UNIQUEIDENTIFIER NOT NULL PRIMARY KEY,
    incident_id UNIQUEIDENTIFIER NOT NULL,
    update_id UNIQUEIDENTIFIER NOT NULL,
    user_id UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    channel VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL,
    room_name NVARCHAR(200) NULL,
    attempts INT NOT NULL CHECK (attempts > 0),
    next_attempt_at DATETIME2(7) NULL,
    last_error NVARCHAR(4000) NULL,
    created_at DATETIME2(7) NOT NULL,
    inbox_created_at DATETIME2(7) NOT NULL,
    sent_at DATETIME2(7) NOT NULL,
    read_at DATETIME2(7) NULL,
    CONSTRAINT FK_incident_notices_update FOREIGN KEY (incident_id, update_id)
        REFERENCES incident_updates(incident_id, id),
    CONSTRAINT UQ_incident_notices_recipient UNIQUE (update_id, user_id, channel),
    CONSTRAINT CK_incident_notices_in_app CHECK (channel = 'IN_APP' AND status = 'SENT')
);
CREATE INDEX IX_incident_notices_inbox ON incident_notices(user_id, channel, created_at DESC, id);
CREATE INDEX IX_incident_notices_unread ON incident_notices(user_id, read_at);
CREATE INDEX IX_incident_notices_incident_user ON incident_notices(incident_id, user_id);
