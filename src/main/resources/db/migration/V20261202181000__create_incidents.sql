CREATE SEQUENCE incident_code_seq AS BIGINT START WITH 1 INCREMENT BY 1;

CREATE TABLE incidents (
    id UNIQUEIDENTIFIER NOT NULL PRIMARY KEY,
    code VARCHAR(24) NOT NULL UNIQUE,
    type VARCHAR(16) NOT NULL CHECK (type IN ('ELECTRICITY', 'WATER', 'WIFI')),
    severity VARCHAR(8) NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
    status VARCHAR(16) NOT NULL CHECK (status IN ('INVESTIGATING', 'IN_PROGRESS', 'RESTORED', 'CANCELLED')),
    title NVARCHAR(200) NOT NULL,
    workaround NVARCHAR(2000) NULL,
    owner_id UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    detected_at DATETIME2(7) NOT NULL,
    next_update_due_at DATETIME2(7) NULL,
    estimated_restore_at DATETIME2(7) NULL,
    restored_at DATETIME2(7) NULL,
    cancelled_at DATETIME2(7) NULL,
    version BIGINT NOT NULL CHECK (version > 0),
    created_by UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    created_at DATETIME2(7) NOT NULL,
    updated_at DATETIME2(7) NOT NULL,
    CONSTRAINT CK_incident_status_times CHECK (
        (status IN ('INVESTIGATING', 'IN_PROGRESS') AND next_update_due_at IS NOT NULL
            AND restored_at IS NULL AND cancelled_at IS NULL)
        OR (status = 'RESTORED' AND next_update_due_at IS NULL AND restored_at IS NOT NULL AND cancelled_at IS NULL)
        OR (status = 'CANCELLED' AND next_update_due_at IS NULL AND restored_at IS NULL AND cancelled_at IS NOT NULL)
    )
);
CREATE INDEX IX_incidents_created ON incidents(created_at, id);

CREATE TABLE incident_areas (
    incident_id UNIQUEIDENTIFIER NOT NULL REFERENCES incidents(id),
    building_node_id UNIQUEIDENTIFIER NOT NULL REFERENCES building_nodes(id),
    CONSTRAINT PK_incident_areas PRIMARY KEY (incident_id, building_node_id)
);
CREATE INDEX IX_incident_areas_node ON incident_areas(building_node_id, incident_id);

CREATE TABLE incident_updates (
    id UNIQUEIDENTIFIER NOT NULL PRIMARY KEY,
    incident_id UNIQUEIDENTIFIER NOT NULL REFERENCES incidents(id),
    sequence BIGINT NOT NULL,
    kind VARCHAR(20) NOT NULL,
    visibility VARCHAR(8) NOT NULL CHECK (visibility IN ('PUBLIC', 'INTERNAL')),
    message NVARCHAR(4000) NOT NULL,
    from_status VARCHAR(16) NULL,
    to_status VARCHAR(16) NULL,
    status_snapshot VARCHAR(16) NOT NULL,
    title_snapshot NVARCHAR(200) NOT NULL,
    next_update_due_at DATETIME2(7) NULL,
    estimated_restore_at DATETIME2(7) NULL,
    workaround NVARCHAR(2000) NULL,
    area_snapshot NVARCHAR(MAX) NOT NULL CHECK (ISJSON(area_snapshot) = 1),
    actor_id UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    occurred_at DATETIME2(7) NOT NULL,
    recipient_count INT NOT NULL CHECK (recipient_count >= 0),
    CONSTRAINT UQ_incident_updates_sequence UNIQUE (incident_id, sequence),
    CONSTRAINT UQ_incident_updates_incident_id UNIQUE (incident_id, id)
);

CREATE TABLE incident_command_receipts (
    actor_id UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    resource_id UNIQUEIDENTIFIER NOT NULL,
    key_hash CHAR(64) NOT NULL,
    fingerprint CHAR(64) NOT NULL,
    incident_id UNIQUEIDENTIFIER NOT NULL REFERENCES incidents(id),
    created_at DATETIME2(7) NOT NULL,
    CONSTRAINT PK_incident_command_receipts PRIMARY KEY (actor_id, resource_id, key_hash)
);
