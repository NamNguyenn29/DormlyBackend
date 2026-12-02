CREATE TABLE incident_ticket_links (
    id UNIQUEIDENTIFIER NOT NULL PRIMARY KEY,
    incident_id UNIQUEIDENTIFIER NOT NULL REFERENCES incidents(id),
    ticket_id UNIQUEIDENTIFIER NOT NULL REFERENCES tickets(id),
    linked_by UNIQUEIDENTIFIER NOT NULL REFERENCES users(id),
    linked_at DATETIME2(7) NOT NULL,
    unlinked_by UNIQUEIDENTIFIER NULL REFERENCES users(id),
    unlinked_at DATETIME2(7) NULL,
    unlink_reason NVARCHAR(4000) NULL,
    CONSTRAINT CK_incident_link_unlink CHECK (
        (unlinked_at IS NULL AND unlinked_by IS NULL AND unlink_reason IS NULL)
        OR (unlinked_at IS NOT NULL AND unlinked_by IS NOT NULL AND unlink_reason IS NOT NULL)
    )
);
CREATE UNIQUE INDEX UQ_current_incident_per_ticket ON incident_ticket_links(ticket_id) WHERE unlinked_at IS NULL;
CREATE INDEX IX_incident_ticket_links_incident ON incident_ticket_links(incident_id, unlinked_at, ticket_id);
