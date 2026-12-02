package com.example.DormlyBackend.policy;

import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.enums.Gender;
import com.example.DormlyBackend.enums.PlacementFailureCode;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The mandatory conditions for placing a student in a room: configured capacity, open status, gender
 * and free beds. Every assignment path (manual, automatic, direct creation, extension, transfer) asks
 * this class, and none of these conditions is ever relaxed. Preferences such as friends or habits are
 * ranked elsewhere, only among rooms this policy accepts.
 *
 * <p>Gender rules, in order:
 * <ul>
 *   <li>The effective policy is the room's own, otherwise the nearest ancestor's.</li>
 *   <li>{@code MIXED} accepts anyone.</li>
 *   <li>{@code MALE}/{@code FEMALE} accepts only a student recorded with that gender.</li>
 *   <li>Without a policy, a room must not end up mixed: an occupied room accepts the student only if
 *       the student and every overlapping occupant are recorded with the same gender.</li>
 * </ul>
 * A gender that was never recorded cannot be verified, so it is refused rather than assumed.
 */
@Component
public class RoomPlacementPolicy {

    private static final Set<String> OPEN_STATUSES = Set.of("ENABLE", "AVAILABLE", "ACTIVE", "VACANT", "OPEN");

    /**
     * @param room          target room; its parent chain must be loadable
     * @param studentGender null when never recorded
     * @param otherStays    stays of other students in this room overlapping the period; each needs its user
     * @param start         first moment of the requested stay
     * @param end           end of the requested stay (exclusive), or null when open-ended
     * @return the first condition that fails, or empty when the student may be placed
     */
    public Optional<PlacementFailureCode> refusal(BuildingNode room, Gender studentGender,
                                                  List<RoomAssignment> otherStays,
                                                  LocalDateTime start, LocalDateTime end) {
        if (room.getMaxCapacity() == null || room.getMaxCapacity() <= 0) {
            return Optional.of(PlacementFailureCode.ROOM_NOT_CONFIGURED);
        }
        if (room.getStatus() != null && !OPEN_STATUSES.contains(room.getStatus().toUpperCase(Locale.ROOT))) {
            return Optional.of(PlacementFailureCode.ROOM_UNAVAILABLE);
        }
        Optional<PlacementFailureCode> genderRefusal = genderRefusal(room, studentGender, otherStays);
        if (genderRefusal.isPresent()) {
            return genderRefusal;
        }
        if (peakOccupancy(otherStays, start, end) >= room.getMaxCapacity()) {
            return Optional.of(PlacementFailureCode.ROOM_FULL);
        }
        return Optional.empty();
    }

    private Optional<PlacementFailureCode> genderRefusal(BuildingNode room, Gender studentGender,
                                                         List<RoomAssignment> otherStays) {
        Gender policy = effectiveGenderPolicy(room);
        if (policy == Gender.MIXED) {
            return Optional.empty();
        }
        if (policy != null) {
            if (studentGender == null) {
                return Optional.of(PlacementFailureCode.GENDER_UNVERIFIABLE);
            }
            return studentGender == policy
                    ? Optional.empty()
                    : Optional.of(PlacementFailureCode.GENDER_NOT_ALLOWED);
        }
        if (otherStays.isEmpty()) {
            return Optional.empty();
        }
        List<Gender> occupantGenders = otherStays.stream().map(stay -> stay.getUser().getGender()).toList();
        if (studentGender != null
                && occupantGenders.stream().filter(Objects::nonNull).anyMatch(g -> g != studentGender)) {
            return Optional.of(PlacementFailureCode.GENDER_NOT_ALLOWED);
        }
        return studentGender == null || occupantGenders.contains(null)
                ? Optional.of(PlacementFailureCode.GENDER_UNVERIFIABLE)
                : Optional.empty();
    }

    private Gender effectiveGenderPolicy(BuildingNode room) {
        for (BuildingNode node = room; node != null; node = node.getParent()) {
            if (node.getGenderPolicy() != null) {
                return node.getGenderPolicy();
            }
        }
        return null;
    }

    /** Highest number of other students present at any one moment of the requested period. */
    private long peakOccupancy(List<RoomAssignment> stays, LocalDateTime start, LocalDateTime end) {
        // Occupancy only rises when a stay begins, so the peak is at the period start or at an arrival.
        Stream<LocalDateTime> arrivals = stays.stream()
                .map(RoomAssignment::getStartDate)
                .filter(arrival -> arrival.isAfter(start) && (end == null || arrival.isBefore(end)));
        return Stream.concat(Stream.of(start), arrivals)
                .mapToLong(moment -> stays.stream().filter(stay -> isPresent(stay, moment)).count())
                .max()
                .orElse(0L);
    }

    private boolean isPresent(RoomAssignment stay, LocalDateTime moment) {
        return !stay.getStartDate().isAfter(moment)
                && (stay.getEndDate() == null || stay.getEndDate().isAfter(moment));
    }
}
