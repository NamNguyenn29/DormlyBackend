package com.example.DormlyBackend.policy;

import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.enums.PlacementFailureCode;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoomPlacementPolicyTest {

    private static final LocalDateTime START = LocalDateTime.of(2027, 1, 1, 12, 0);

    private final RoomPlacementPolicy policy = new RoomPlacementPolicy();

    @Test
    void acceptsEveryKnownOpenStatusIncludingTheDefaultOne() {
        for (String status : new String[]{null, "ENABLE", "enable", "AVAILABLE", "ACTIVE", "VACANT", "OPEN"}) {
            BuildingNode room = room(1L, null);
            room.setStatus(status);

            assertEquals(Optional.empty(), refusal(room, Gender.MALE, List.of()), String.valueOf(status));
        }
    }

    @Test
    void refusesAnyOtherStatus() {
        BuildingNode room = room(1L, null);
        room.setStatus("MAINTENANCE");

        assertEquals(Optional.of(PlacementFailureCode.ROOM_UNAVAILABLE), refusal(room, Gender.MALE, List.of()));
    }

    @Test
    void refusesARoomWithoutCapacity() {
        assertEquals(Optional.of(PlacementFailureCode.ROOM_NOT_CONFIGURED),
                refusal(room(null, null), Gender.MALE, List.of()));
    }

    @Test
    void inheritsTheGenderPolicyFromTheParent() {
        BuildingNode room = room(2L, null);
        room.setParent(room(null, Gender.FEMALE));

        assertEquals(Optional.of(PlacementFailureCode.GENDER_NOT_ALLOWED), refusal(room, Gender.MALE, List.of()));
    }

    @Test
    void mixedRoomsAcceptAnyone() {
        assertEquals(Optional.empty(), refusal(room(2L, Gender.MIXED), null, List.of(stay(Gender.MALE, 0, null))));
    }

    @Test
    void roomWithoutPolicyRefusesAnOccupantOfUnknownGender() {
        assertEquals(Optional.of(PlacementFailureCode.GENDER_UNVERIFIABLE),
                refusal(room(2L, null), Gender.MALE, List.of(stay(null, 0, null))));
    }

    @Test
    void countsOnlyStaysThatOverlapEachOther() {
        List<RoomAssignment> backToBack = List.of(stay(Gender.MALE, 1, 5), stay(Gender.MALE, 5, 9));

        assertEquals(Optional.empty(), refusal(room(2L, null), Gender.MALE, backToBack));
        assertEquals(Optional.of(PlacementFailureCode.ROOM_FULL),
                refusal(room(1L, null), Gender.MALE, backToBack));
    }

    @Test
    void ignoresACancelledStayThatNeverRan() {
        assertEquals(Optional.empty(), refusal(room(1L, null), Gender.MALE, List.of(stay(Gender.MALE, 3, 3))));
    }

    private Optional<PlacementFailureCode> refusal(BuildingNode room, Gender gender, List<RoomAssignment> others) {
        return policy.refusal(room, gender, others, START, null);
    }

    private BuildingNode room(Long capacity, Gender genderPolicy) {
        BuildingNode room = new BuildingNode();
        room.setMaxCapacity(capacity);
        room.setGenderPolicy(genderPolicy);
        room.setStatus("AVAILABLE");
        return room;
    }

    private RoomAssignment stay(Gender gender, int fromDay, Integer toDay) {
        User occupant = new User();
        occupant.setGender(gender);
        RoomAssignment stay = new RoomAssignment();
        stay.setUser(occupant);
        stay.setStartDate(START.plusDays(fromDay));
        stay.setEndDate(toDay == null ? null : START.plusDays(toDay));
        return stay;
    }
}
