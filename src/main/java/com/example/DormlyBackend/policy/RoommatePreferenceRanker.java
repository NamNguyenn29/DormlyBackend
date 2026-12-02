package com.example.DormlyBackend.policy;

import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.entity.information.StudentProfile;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * Orders rooms by the student's soft preferences. It only ever chooses among rooms that already
 * satisfy {@link RoomPlacementPolicy}, so a preference that cannot be met is simply given up.
 *
 * <p>With sleep-rhythm data the room whose residents have the most similar habit scores wins;
 * without it, the emptiest room wins. Friend requests are resolved by the caller before ranking.
 */
@Component
public class RoommatePreferenceRanker {

    private static final double FULL_COMPATIBILITY = 100.0;
    private static final int NEUTRAL_SCORE = 50;

    private static final List<Function<StudentProfile, Integer>> HABIT_SCORES = List.of(
            StudentProfile::getSleepRhythmScore,
            StudentProfile::getWakeRhythmScore,
            StudentProfile::getQuietPreferenceScore,
            StudentProfile::getSocialPreferenceScore,
            StudentProfile::getStudyHabitScore,
            StudentProfile::getRoutineStrictnessScore,
            StudentProfile::getAdaptabilityScore);

    /**
     * @param rooms            non-empty list of acceptable rooms
     * @param student          profile of the student being placed, or null when there is none
     * @param staysByRoom      overlapping stays of other students, keyed by room id
     * @param residentProfiles profiles of those students, keyed by user id
     * @return the preferred room; ties resolve to the earliest room in {@code rooms}
     */
    public BuildingNode best(List<BuildingNode> rooms, StudentProfile student,
                             Map<UUID, List<RoomAssignment>> staysByRoom,
                             Map<UUID, StudentProfile> residentProfiles) {
        Comparator<BuildingNode> preference;
        if (student != null && student.getSleepRhythmScore() != null) {
            preference = Comparator.comparingDouble((BuildingNode room) ->
                    compatibility(student, staysByRoom.getOrDefault(room.getId(), List.of()), residentProfiles))
                    .reversed();
        } else {
            preference = Comparator.comparingInt(room -> staysByRoom.getOrDefault(room.getId(), List.of()).size());
        }
        return rooms.stream().min(preference).orElseThrow();
    }

    private double compatibility(StudentProfile student, List<RoomAssignment> stays,
                                 Map<UUID, StudentProfile> residentProfiles) {
        return stays.stream()
                .map(stay -> residentProfiles.get(stay.getUser().getId()))
                .filter(java.util.Objects::nonNull)
                .mapToDouble(resident -> compatibility(student, resident))
                .average()
                .orElse(FULL_COMPATIBILITY);
    }

    private double compatibility(StudentProfile a, StudentProfile b) {
        double averageDifference = HABIT_SCORES.stream()
                .mapToInt(score -> Math.abs(valueOf(score, a) - valueOf(score, b)))
                .average()
                .orElse(0);
        return FULL_COMPATIBILITY - averageDifference;
    }

    private int valueOf(Function<StudentProfile, Integer> score, StudentProfile profile) {
        Integer value = score.apply(profile);
        return value != null ? value : NEUTRAL_SCORE;
    }
}
