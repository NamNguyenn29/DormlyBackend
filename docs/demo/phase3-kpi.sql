-- Run explicitly with sqlcmd -b after Flyway on the disposable local database.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_NULLS ON;
IF DB_NAME() COLLATE Latin1_General_100_BIN2 <> 'dormly_kpi_demo'
    THROW 51000, 'Target must be the disposable dormly_kpi_demo database.', 1;

BEGIN TRANSACTION;
DECLARE @lock_result int;
EXEC @lock_result = sp_getapplock @Resource = 'dormly-kpi-demo-v1',
    @LockMode = 'Exclusive', @LockOwner = 'Transaction', @LockTimeout = 10000;
IF @lock_result < 0 THROW 51000, 'Could not lock the demo loader.', 1;
IF OBJECT_ID(N'dbo.phase3_kpi_demo_v1', N'U') IS NOT NULL
BEGIN
    COMMIT;
    PRINT 'Phase 3 KPI demo v1 is already installed.';
    RETURN;
END;
IF COL_LENGTH('dbo.incident_updates', 'affected_resident_count') IS NULL
    THROW 51000, 'Start the backend once to apply Flyway before loading the demo.', 1;

DECLARE @seedAt datetime2 = '2026-11-01T00:00:00';
DECLARE @password nvarchar(255) = '$2b$10$Rcs5nYV3YTYs0N/KVuwRCusZBVnZ4n1KFCEGQBW0FRtb5DR9tEZyW';
DECLARE @admin uniqueidentifier = 'da300000-0000-0000-0000-000000000001';
DECLARE @staff uniqueidentifier = 'da300000-0000-0000-0000-000000000002';
DECLARE @manager uniqueidentifier = 'da300000-0000-0000-0000-000000000003';
DECLARE @linh uniqueidentifier = 'da300000-0000-0000-0000-000000000004';
DECLARE @bao uniqueidentifier = 'da300000-0000-0000-0000-000000000005';
DECLARE @mai uniqueidentifier = 'da300000-0000-0000-0000-000000000006';
DECLARE @accounts TABLE (id uniqueidentifier, alias varchar(20), full_name nvarchar(60), role varchar(10));
INSERT @accounts VALUES
    (@admin, 'admin', N'An Demo', 'ADMIN'), (@staff, 'staff', N'Hoa Demo', 'STAFF'),
    (@manager, 'manager', N'Minh Demo', 'MANAGER'), (@linh, 'linh', N'Linh Demo', 'USER'),
    (@bao, 'bao', N'Bao Demo', 'USER'), (@mai, 'mai', N'Mai Demo', 'USER');
IF EXISTS (SELECT 1 FROM @accounts a WHERE NOT EXISTS (SELECT 1 FROM roles r WHERE r.name = a.role))
    THROW 51000, 'Run the baseline role migrations first.', 1;
INSERT users (id, email, full_name, password, is_active, created_at)
SELECT id, CONCAT('kpi.', alias, '@dormly.example'), full_name, @password, 1, @seedAt FROM @accounts;
INSERT user_roles (user_id, role_id)
SELECT a.id, r.id FROM @accounts a JOIN roles r ON r.name = a.role;

DECLARE @blockType uniqueidentifier = 'da310000-0000-0000-0000-000000000001';
DECLARE @floorType uniqueidentifier = 'da310000-0000-0000-0000-000000000002';
DECLARE @roomType uniqueidentifier = 'da310000-0000-0000-0000-000000000003';
INSERT node_types (id, name, level, created_at) VALUES
    (@blockType, N'KPI Demo Block', 1, @seedAt), (@floorType, N'KPI Demo Floor', 2, @seedAt),
    (@roomType, N'KPI Demo Room', 3, @seedAt);
DECLARE @blockA uniqueidentifier = 'da320000-0000-0000-0000-000000000001';
DECLARE @floorA uniqueidentifier = 'da320000-0000-0000-0000-000000000002';
DECLARE @roomA uniqueidentifier = 'da320000-0000-0000-0000-000000000003';
DECLARE @blockB uniqueidentifier = 'da320000-0000-0000-0000-000000000004';
DECLARE @floorB uniqueidentifier = 'da320000-0000-0000-0000-000000000005';
DECLARE @roomB uniqueidentifier = 'da320000-0000-0000-0000-000000000006';
INSERT building_nodes (id, parent_id, node_type_id, name, max_capacity, current_occupancy, status, created_at)
VALUES (@blockA, NULL, @blockType, N'KPI Demo A', NULL, 0, 'ACTIVE', @seedAt),
       (@blockB, NULL, @blockType, N'KPI Demo B', NULL, 0, 'ACTIVE', @seedAt);
INSERT building_nodes (id, parent_id, node_type_id, name, max_capacity, current_occupancy, status, created_at)
VALUES (@floorA, @blockA, @floorType, N'Floor A1', NULL, 0, 'ACTIVE', @seedAt),
       (@floorB, @blockB, @floorType, N'Floor B1', NULL, 0, 'ACTIVE', @seedAt);
INSERT building_nodes (id, parent_id, node_type_id, name, max_capacity, current_occupancy, status, created_at)
VALUES (@roomA, @floorA, @roomType, N'Room A101', 4, 2, 'ACTIVE', @seedAt),
       (@roomB, @floorB, @roomType, N'Room B101', 4, 1, 'ACTIVE', @seedAt);
INSERT room_assignments (user_id, room_node_id, start_date, created_at)
VALUES (@linh, @roomA, @seedAt, @seedAt), (@bao, @roomA, @seedAt, @seedAt), (@mai, @roomB, @seedAt, @seedAt);

DECLARE @a uniqueidentifier = 'da330000-0000-0000-0000-000000000001';
DECLARE @b uniqueidentifier = 'da330000-0000-0000-0000-000000000002';
DECLARE @c uniqueidentifier = 'da330000-0000-0000-0000-000000000003';
DECLARE @d uniqueidentifier = 'da330000-0000-0000-0000-000000000004';
DECLARE @e uniqueidentifier = 'da330000-0000-0000-0000-000000000005';
DECLARE @a1 uniqueidentifier = NEWID(), @a2 uniqueidentifier = NEWID(), @a3 uniqueidentifier = NEWID();
DECLARE @b1 uniqueidentifier = NEWID(), @c1 uniqueidentifier = NEWID(), @d1 uniqueidentifier = NEWID(), @e1 uniqueidentifier = NEWID();
-- Logical closure IDs intentionally differ from the ticket_history_events row IDs.
DECLARE @aClose1 uniqueidentifier = NEWID(), @aClose2 uniqueidentifier = NEWID(), @aClose3 uniqueidentifier = NEWID();
DECLARE @bClose uniqueidentifier = NEWID(), @cClose uniqueidentifier = NEWID();
DECLARE @t TABLE (
    id uniqueidentifier, code varchar(20), reporter uniqueidentifier, room uniqueidentifier,
    category varchar(50), title nvarchar(80), status varchar(50), priority varchar(50), cycle uniqueidentifier,
    opened datetime2, response_hours int, response_at datetime2, first_resolved datetime2, latest_resolved datetime2,
    closed datetime2, close_reason varchar(50), closure uniqueidentifier
);
INSERT @t VALUES
    (@a, 'KPI-DEMO-1', @linh, @roomA, 'MAINTENANCE', N'Recurring tap leak', 'CLOSED', 'MEDIUM', @a3,
     '2026-11-22T08:00:00', 8, '2026-11-22T10:00:00', '2026-11-22T20:00:00', '2026-11-24T09:00:00',
     '2026-11-27T09:00:00', 'AUTO_CLOSED', @aClose3),
    (@b, 'KPI-DEMO-2', @bao, @roomA, 'FACILITY', N'Corridor light outage', 'CLOSED', 'HIGH', @b1,
     '2026-11-23T08:00:00', 1, '2026-11-23T10:00:00', '2026-11-23T16:00:00', '2026-11-23T16:00:00',
     '2026-11-23T17:00:00', 'STUDENT_CONFIRMED', @bClose),
    (@c, 'KPI-DEMO-3', @mai, @roomB, 'MAINTENANCE', N'Loose cupboard hinge', 'CLOSED', 'MEDIUM', @c1,
     '2026-11-24T08:00:00', 8, '2026-11-24T12:00:00', '2026-11-25T08:00:00', '2026-11-25T08:00:00',
     '2026-11-25T09:00:00', 'ADMIN_CLOSED', @cClose),
    (@d, 'KPI-DEMO-4', @linh, @roomA, 'FACILITY', N'Window screen adjustment', 'IN_PROGRESS', 'LOW', @d1,
     '2026-11-29T08:00:00', 24, '2026-11-29T11:00:00', NULL, NULL, NULL, NULL, NULL),
    (@e, 'KPI-DEMO-5', @mai, @roomB, 'ROOMMATE', N'Shared desk request', 'OPEN', 'LOW', @e1,
     '2026-12-02T09:00:00', 24, '2026-12-02T10:00:00', NULL, NULL, NULL, NULL, NULL);
INSERT tickets (id, code, reporter_id, building_node_id, category, title, description, status, priority,
    current_cycle_id, created_at, phase3_enabled_at, data_origin, response_started_at, baseline_response_due_at,
    response_due_at, response_policy_snapshot, first_response_at, response_ended_at, response_outcome, first_resolved_at,
    latest_resolved_at, resolved_at, closed_at, close_reason, last_closure_event_id)
SELECT id, code, reporter, room, category, title, N'Fictional capstone ticket', status, priority,
    cycle, opened, opened, 'DEMO', opened, DATEADD(hour, response_hours, opened),
    DATEADD(hour, response_hours, opened), 'v1', response_at, response_at, 'RESPONDED', first_resolved,
    latest_resolved, latest_resolved, closed, close_reason, closure
FROM @t;
INSERT ticket_assignees (ticket_id, user_id)
VALUES (@a, @staff), (@b, @staff), (@c, @admin), (@d, @staff), (@d, @admin);

DECLARE @cycles TABLE (id uniqueidentifier, ticket uniqueidentifier, n int, opened datetime2, resolved datetime2);
INSERT @cycles SELECT IIF(id = @a, @a1, cycle), id, 1, opened, first_resolved FROM @t;
INSERT @cycles VALUES
    (@a2, @a, 2, '2026-11-23T03:00:00', '2026-11-23T09:00:00'),
    (@a3, @a, 3, '2026-11-24T03:00:00', '2026-11-24T09:00:00');
INSERT ticket_processing_cycles (id, ticket_id, cycle_no, opened_at, opened_by, resolved_at, ended_at, end_outcome,
    priority_snapshot, policy_snapshot, baseline_resolution_due_at, resolution_due_at, created_at)
SELECT c.id, c.ticket, c.n, c.opened, IIF(c.n = 1, t.reporter, @staff), c.resolved, c.resolved,
    CASE WHEN c.resolved IS NOT NULL THEN 'RESOLVED' END, t.priority, 'v1', d.due, d.due, c.opened
FROM @cycles c JOIN @t t ON t.id = c.ticket
CROSS APPLY (SELECT DATEADD(hour, CASE t.priority WHEN 'LOW' THEN 120 WHEN 'MEDIUM' THEN 72 ELSE 24 END, c.opened)) d(due);

INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note)
SELECT t.id, c.id, 1, 'CREATED', t.reporter, t.opened, NULL, 'OPEN', t.title
FROM @t t JOIN @cycles c ON c.ticket = t.id AND c.n = 1;
-- This notice precedes the first qualifying staff comment.
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, occurred_at, from_status, to_status, note)
VALUES (@a, @a1, 2, 'ASSIGNMENT_ATTENTION_OPENED', '2026-11-22T08:10:00', 'OPEN', 'OPEN', N'Automatic notice');
DECLARE @comments TABLE (id uniqueidentifier, ticket uniqueidentifier, author uniqueidentifier, at datetime2, body nvarchar(100));
INSERT @comments SELECT NEWID(), id, @staff, response_at, N'We have reviewed the report and will investigate.' FROM @t;
INSERT ticket_comments (id, ticket_id, author_id, body, is_internal, created_at)
SELECT id, ticket, author, body, 0, at FROM @comments;
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note, payload)
SELECT t.id, c.id, 3, 'FIRST_RESPONSE', p.author, p.at, 'OPEN', 'OPEN', p.body, CONCAT('{"commentId":"', p.id, '"}')
FROM @t t JOIN @cycles c ON c.ticket = t.id AND c.n = 1 JOIN @comments p ON p.ticket = t.id;
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note)
SELECT t.id, c.id, 4, 'STARTED', @staff, DATEADD(minute, 5, t.response_at), 'OPEN', 'IN_PROGRESS', N'Work started'
FROM @t t JOIN @cycles c ON c.ticket = t.id AND c.n = 1 WHERE t.id <> @e;
DECLARE @resolutions TABLE (id uniqueidentifier, cycle uniqueidentifier, ticket uniqueidentifier, n int, at datetime2);
INSERT @resolutions SELECT NEWID(), id, ticket, n, resolved FROM @cycles WHERE resolved IS NOT NULL;
INSERT ticket_comments (id, ticket_id, author_id, body, is_internal, created_at)
SELECT id, ticket, @staff, N'Repair completed and checked.', 0, at FROM @resolutions;
UPDATE c SET resolution_comment_id = r.id
FROM ticket_processing_cycles c JOIN @resolutions r ON r.cycle = c.id;
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note, payload)
SELECT ticket, cycle, 5 + (n - 1) * 4, 'RESOLVED', @staff, at, 'IN_PROGRESS', 'RESOLVED',
    N'Repair completed and checked.', CONCAT('{"commentId":"', id, '"}') FROM @resolutions;

DECLARE @closures TABLE (anchor uniqueidentifier, ticket uniqueidentifier, cycle uniqueidentifier, n int,
    mode varchar(50), actor uniqueidentifier, at datetime2, note nvarchar(120));
INSERT @closures VALUES
    (@aClose1, @a, @a1, 1, 'STUDENT_CONFIRMED', @linh, '2026-11-23T01:00:00', N'Repair verified by resident.'),
    (@aClose2, @a, @a2, 2, 'ADMIN_CLOSED', @admin, '2026-11-24T01:00:00', N'Technician verified the repair during inspection.'),
    (@aClose3, @a, @a3, 3, 'AUTO_CLOSED', NULL, '2026-11-27T09:00:00', N'Confirmation window expired.'),
    (@bClose, @b, @b1, 1, 'STUDENT_CONFIRMED', @bao, '2026-11-23T17:00:00', N'Corridor lighting verified.'),
    (@cClose, @c, @c1, 1, 'ADMIN_CLOSED', @admin, '2026-11-25T09:00:00', N'Follow-up inspection confirmed replacement.');
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note, payload)
SELECT ticket, cycle, 6 + (n - 1) * 4, mode, actor, at, 'RESOLVED', 'CLOSED', note, CONCAT('{"closureEventId":"', anchor, '"}')
FROM @closures;

DECLARE @reopens TABLE (id uniqueidentifier, ticket uniqueidentifier, closure uniqueidentifier, n int,
    previous_cycle uniqueidentifier, next_cycle uniqueidentifier, requester uniqueidentifier, requested datetime2, reviewed datetime2);
INSERT @reopens VALUES
    (NEWID(), @a, @aClose1, 1, @a1, @a2, @linh, '2026-11-23T02:00:00', '2026-11-23T03:00:00'),
    (NEWID(), @a, @aClose2, 2, @a2, @a3, @linh, '2026-11-24T02:00:00', '2026-11-24T03:00:00'),
    (NEWID(), @b, @bClose, 1, @b1, NULL, @bao, '2026-11-23T18:00:00', NULL);
INSERT ticket_reopen_requests (id, ticket_id, closure_event_id, requester_id, reason, requested_at, status,
    reviewer_id, reviewed_at, decision_reason)
SELECT id, ticket, closure, requester, N'The same issue returned after closure.', requested,
    IIF(reviewed IS NULL, 'PENDING', 'APPROVED'), IIF(reviewed IS NULL, NULL, @staff), reviewed,
    IIF(reviewed IS NULL, NULL, N'Technician verified the recurrence.') FROM @reopens;
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note, payload)
SELECT ticket, previous_cycle, 7 + (n - 1) * 4, 'REOPEN_REQUESTED', requester, requested, 'CLOSED', 'CLOSED',
    N'The same issue returned after closure.', CONCAT('{"requestId":"', id, '","closureEventId":"', closure, '"}') FROM @reopens;
INSERT ticket_history_events (ticket_id, cycle_id, sequence, type, actor_id, occurred_at, from_status, to_status, note, payload)
SELECT ticket, next_cycle, 8 + (n - 1) * 4, 'REOPEN_APPROVED', @staff, reviewed, 'CLOSED', 'IN_PROGRESS',
    N'Technician verified the recurrence.', CONCAT('{"requestId":"', id, '"}') FROM @reopens WHERE reviewed IS NOT NULL;

DECLARE @water uniqueidentifier = 'da340000-0000-0000-0000-000000000001';
DECLARE @wifi uniqueidentifier = 'da340000-0000-0000-0000-000000000002';
INSERT incidents (id, code, type, severity, status, title, owner_id, detected_at, next_update_due_at, restored_at,
    version, created_by, created_at, updated_at)
VALUES
    (@water, 'KPI-DEMO-WATER', 'WATER', 'HIGH', 'RESTORED', N'Water supply interruption', @staff, '2026-11-29T08:50:00',
     NULL, '2026-11-29T10:45:00', 5, @staff, '2026-11-29T09:00:00', '2026-11-29T10:45:00'),
    (@wifi, 'KPI-DEMO-WIFI', 'WIFI', 'MEDIUM', 'INVESTIGATING', N'Intermittent Wi-Fi', @staff, '2026-12-02T09:40:00',
     '2026-12-02T13:00:00', NULL, 1, @staff, '2026-12-02T10:00:00', '2026-12-02T10:00:00');
INSERT incident_areas (incident_id, building_node_id) VALUES (@water, @floorA), (@wifi, @floorB);
DECLARE @updates TABLE (id uniqueidentifier, incident uniqueidentifier, n bigint, kind varchar(20), visibility varchar(8),
    at datetime2, due datetime2, status varchar(16), body nvarchar(120), affected int);
INSERT @updates VALUES
    (NEWID(), @water, 1, 'OPENED', 'PUBLIC', '2026-11-29T09:00:00', '2026-11-29T10:00:00',
     'INVESTIGATING', N'We are investigating a water interruption on floor A1.', 2),
    (NEWID(), @water, 2, 'INTERNAL_NOTE', 'INTERNAL', '2026-11-29T09:10:00', '2026-11-29T10:00:00',
     'INVESTIGATING', N'Technician assigned to inspect the valve.', NULL),
    (NEWID(), @water, 3, 'PROGRESS', 'PUBLIC', '2026-11-29T09:40:00', '2026-11-29T10:10:00',
     'INVESTIGATING', N'The technician located the faulty valve.', 2),
    (NEWID(), @water, 4, 'PROGRESS', 'PUBLIC', '2026-11-29T10:20:00', '2026-11-29T11:00:00',
     'INVESTIGATING', N'The replacement is installed and being tested.', 2),
    (NEWID(), @water, 5, 'RESTORED', 'PUBLIC', '2026-11-29T10:45:00', NULL,
     'RESTORED', N'The water supply is back in service.', 2),
    (NEWID(), @wifi, 1, 'OPENED', 'PUBLIC', '2026-12-02T10:00:00', '2026-12-02T13:00:00',
     'INVESTIGATING', N'We are investigating unstable Wi-Fi on floor B1.', 1);
INSERT incident_updates (id, incident_id, sequence, kind, visibility, message, from_status, to_status, status_snapshot,
    title_snapshot, next_update_due_at, area_snapshot, actor_id, occurred_at, recipient_count, affected_resident_count)
SELECT u.id, u.incident, u.n, u.kind, u.visibility, u.body, LAG(u.status) OVER (PARTITION BY u.incident ORDER BY u.n),
    u.status, u.status, i.title, u.due,
    CONCAT('[{"nodeId":"', a.building_node_id, '","name":"', b.name, '","path":["', parent.name, '","', b.name, '"]}]'),
    @staff, u.at, COALESCE(u.affected, 0), u.affected
FROM @updates u JOIN incidents i ON i.id = u.incident JOIN incident_areas a ON a.incident_id = u.incident
JOIN building_nodes b ON b.id = a.building_node_id JOIN building_nodes parent ON parent.id = b.parent_id;
INSERT incident_notices (id, incident_id, update_id, user_id, channel, status, room_name, attempts, created_at,
    inbox_created_at, sent_at, read_at)
SELECT NEWID(), u.incident, u.id, r.user_id, 'IN_APP', 'SENT', r.room_name, 1, u.at, u.at, u.at,
    CASE WHEN r.user_id = @linh AND u.n = 1 THEN DATEADD(minute, 5, u.at) END
FROM @updates u JOIN (VALUES (@water, @linh, N'Room A101'), (@water, @bao, N'Room A101'),
    (@wifi, @mai, N'Room B101')) r(incident_id, user_id, room_name) ON r.incident_id = u.incident
WHERE u.visibility = 'PUBLIC';

CREATE TABLE dbo.phase3_kpi_demo_v1 (installed_at datetime2 NOT NULL);
INSERT dbo.phase3_kpi_demo_v1 VALUES (SYSUTCDATETIME());
COMMIT;
PRINT 'Loaded 5 tickets, 7 cycles, 5 closures, 3 reopen requests, 2 incidents, 6 updates and 9 notices.';
