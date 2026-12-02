package com.example.DormlyBackend.repository;

import com.example.DormlyBackend.entity.building.BuildingNode;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface BuildingNodeRepository extends JpaRepository<BuildingNode, UUID> {

    List<BuildingNode> findByNodeType_Level(int level);

    List<BuildingNode> findByParentIsNull();

    /**
     * Nodes automatic assignment may choose from, whatever their status: leaf nodes below a parent,
     * with a positive capacity, at room depth or typed {@code ROOM}. Floors and buildings are excluded.
     */
    @Query("""
            SELECT b
            FROM BuildingNode b
            WHERE b.parent IS NOT NULL
              AND b.children IS EMPTY
              AND b.maxCapacity > 0
              AND (b.nodeType.level >= 3 OR UPPER(b.nodeType.name) = 'ROOM')
            """)
    List<BuildingNode> findAssignableRooms();

    /**
     * Rewrites each room's counter from its assignments that have not ended at {@code at} (future
     * bookings included). This is the only update of {@code currentOccupancy}. Pending entity changes
     * are flushed first; already loaded {@link BuildingNode} instances keep their old counter.
     */
    @Modifying(flushAutomatically = true)
    @Query("""
            UPDATE BuildingNode b
            SET b.currentOccupancy = (SELECT COUNT(ra)
                                      FROM RoomAssignment ra
                                      WHERE ra.roomNode = b
                                        AND (ra.endDate IS NULL OR ra.endDate > :at))
            WHERE b.id IN :roomIds
            """)
    void refreshOccupancy(@Param("roomIds") Collection<UUID> roomIds, @Param("at") LocalDateTime at);
}
