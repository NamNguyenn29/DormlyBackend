-- Transfer requests record the chosen target room and, separately from the decision, whether the
-- student was actually moved. Requests approved before this migration keep NULL: unknown.
-- Guarded per column because Hibernate may already have added some of them on a developer database.
IF COL_LENGTH('transfer_requests', 'to_room_node_id') IS NULL
    ALTER TABLE transfer_requests ADD to_room_node_id UNIQUEIDENTIFIER NULL
        CONSTRAINT fk_transfer_requests_to_room FOREIGN KEY REFERENCES building_nodes(id);

IF COL_LENGTH('transfer_requests', 'execution_status') IS NULL
    ALTER TABLE transfer_requests ADD execution_status NVARCHAR(20) NULL;

IF COL_LENGTH('transfer_requests', 'failure_code') IS NULL
    ALTER TABLE transfer_requests ADD failure_code NVARCHAR(50) NULL;

IF COL_LENGTH('transfer_requests', 'failure_reason') IS NULL
    ALTER TABLE transfer_requests ADD failure_reason NVARCHAR(500) NULL;

IF COL_LENGTH('transfer_requests', 'executed_at') IS NULL
    ALTER TABLE transfer_requests ADD executed_at DATETIME2 NULL;

IF COL_LENGTH('transfer_requests', 'resulting_assignment_id') IS NULL
    ALTER TABLE transfer_requests ADD resulting_assignment_id UNIQUEIDENTIFIER NULL;
