-- Repairs counters that drifted while reassignments did not release the previous room. The counter
-- is derived data: assignments that have not ended, future bookings included. Safe to run again.
-- Assignments themselves are not changed.
UPDATE building_nodes
SET current_occupancy = (SELECT COUNT(*)
                         FROM room_assignments ra
                         WHERE ra.room_node_id = building_nodes.id
                           AND (ra.end_date IS NULL OR ra.end_date > SYSDATETIME()));
