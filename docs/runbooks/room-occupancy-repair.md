# Repairing room occupancy data

## Counters (automatic)

`building_nodes.current_occupancy` is derived data: the number of assignments of the room that have
not ended, future bookings included. Migration `V20261202150100__recount_room_occupancy.sql`
rewrites every counter once at upgrade. Afterwards each assignment change recounts the rooms it
touches.

A counter is not refreshed merely because an end date passes; it is corrected at the room's next
change. Capacity checks read the assignments themselves, so they are not affected. To refresh all
counters at any time, run the statement in that migration again.

Dates are compared with the database clock (`SYSDATETIME()`), and assignments are stored in the
application server's wall-clock time. Run both in the same time zone.

## Assignments (needs a human decision)

Earlier versions could leave data that no recount can fix. Find it with these read-only queries,
then correct each case with the room assignment endpoints (end or move the wrong stay).

Students with more than one stay that has not ended:

```sql
SELECT user_id, COUNT(*) AS open_stays
FROM room_assignments
WHERE end_date IS NULL OR end_date > SYSDATETIME()
GROUP BY user_id
HAVING COUNT(*) > 1;
```

Rooms holding more students than their capacity (bookings that do not overlap in time can show up
here; check the dates):

```sql
SELECT id, name, max_capacity, current_occupancy
FROM building_nodes
WHERE max_capacity IS NOT NULL AND current_occupancy > max_capacity;
```

Current residents without a recorded gender (nobody can be placed with them in a room that has no
gender policy until it is recorded):

```sql
SELECT DISTINCT u.id, u.full_name, a.room_node_id
FROM users u
JOIN room_assignments a ON a.user_id = u.id
WHERE u.gender IS NULL AND (a.end_date IS NULL OR a.end_date > SYSDATETIME());
```

Rooms currently holding more than one gender (compare with the room's or its parents' policy):

```sql
SELECT a.room_node_id
FROM room_assignments a
JOIN users u ON u.id = a.user_id
WHERE a.end_date IS NULL OR a.end_date > SYSDATETIME()
GROUP BY a.room_node_id
HAVING COUNT(DISTINCT u.gender) > 1;
```

Transfer requests approved before execution was tracked (nobody recorded whether the student moved):

```sql
SELECT id, user_id, from_room_node_id, reviewed_at
FROM transfer_requests
WHERE status = 'APPROVED' AND execution_status IS NULL;
```

For each, either leave it as history or call `POST /api/transfer-request/{id}/execute` with a
`toRoomId`. The call moves the student only if they are still in the source room.
