package com.example.DormlyBackend.service;

import com.example.DormlyBackend.dto.request.RoomAssignmentRequest;
import com.example.DormlyBackend.dto.response.RoomAssignmentResponseDto;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.building.BuildingNode;
import com.example.DormlyBackend.entity.building.RoomAssignment;
import com.example.DormlyBackend.entity.information.StudentProfile;
import com.example.DormlyBackend.enums.PlacementFailureCode;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.exception.model.ValidationException;
import com.example.DormlyBackend.mapper.RoomAssignmentMapper;
import com.example.DormlyBackend.policy.RoomPlacementPolicy;
import com.example.DormlyBackend.policy.RoommatePreferenceRanker;
import com.example.DormlyBackend.repository.BuildingNodeRepository;
import com.example.DormlyBackend.repository.RoomAssignmentRepository;
import com.example.DormlyBackend.repository.StudentProfileRepository;
import com.example.DormlyBackend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The only writer of room assignments and of the rooms' occupancy counters.
 *
 * <p>Invariants kept by every operation:
 * <ul>
 *   <li>All writes run under {@link RoomOccupancyLock}, so the conditions checked are still true when
 *       the change commits.</li>
 *   <li>A new or extended stay satisfies {@link RoomPlacementPolicy}, and a student never has two
 *       overlapping stays.</li>
 *   <li>History is preserved: a replaced stay is ended where the new one starts; a booking replaced
 *       before it began is closed as an empty period at the moment of the change.</li>
 *   <li>{@code currentOccupancy} of each touched room is recounted from the assignments that have not
 *       ended (future bookings included), never adjusted by one.</li>
 * </ul>
 * A refused placement throws {@link ValidationException} whose field error carries the
 * {@link PlacementFailureCode} name as its rejected value, before anything is modified.
 */
@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class RoomAssignmentService {

    private static final String CANCELLED_BEFORE_START_NOTE = "Cancelled before it started";
    private static final String FRIEND_PREFERENCE = "friend";

    private final RoomAssignmentRepository roomAssignmentRepository;
    private final UserRepository userRepository;
    private final BuildingNodeRepository buildingNodeRepository;
    private final RoomAssignmentMapper roomAssignmentMapper;
    private final StudentProfileRepository studentProfileRepository;
    private final RoomOccupancyLock occupancyLock;
    private final RoomPlacementPolicy placementPolicy;
    private final RoommatePreferenceRanker preferenceRanker;
    private final Clock clock;

    /**
     * Records a stay for a student who has none in that period. Use {@link #assignManual} to move a
     * student who already has one.
     *
     * @param request user, room and start date are required; a null end date means open-ended
     * @return the created assignment
     * @throws ValidationException when required values are missing or the placement is refused
     * @throws com.example.DormlyBackend.exception.model.ResourceNotFoundException unknown user or room
     */
    public RoomAssignmentResponseDto create(RoomAssignmentRequest request) {
        requireUserAndRoom(request);
        occupancyLock.acquire();
        User user = findUser(request.getUserId());
        BuildingNode room = findRoom(request.getRoomNodeId());
        LocalDateTime start = request.getStartDate() != null ? request.getStartDate() : now();
        requireValidPeriod(start, request.getEndDate());
        if (!overlappingStays(user.getId(), start, request.getEndDate()).isEmpty()) {
            throw refused(PlacementFailureCode.STUDENT_ALREADY_ASSIGNED);
        }
        requirePlaceable(user, room, start, request.getEndDate());
        return roomAssignmentMapper.toDto(openStay(request, user, room, start));
    }

    @Transactional(readOnly = true)
    public RoomAssignmentResponseDto getById(UUID id) {
        return roomAssignmentMapper.toDto(findAssignment(id));
    }

    /**
     * Changes dates, contract or notes; user and room never change. Null values leave the stored
     * value as it is. Shortening a stay is always allowed; starting earlier or ending later must
     * satisfy the same conditions as a new stay.
     *
     * @throws ValidationException when the new period is invalid or the extension is refused
     */
    public RoomAssignmentResponseDto update(UUID id, RoomAssignmentRequest request) {
        occupancyLock.acquire();
        RoomAssignment entity = findAssignment(id);
        LocalDateTime start = request.getStartDate() != null ? request.getStartDate() : entity.getStartDate();
        LocalDateTime end = request.getEndDate() != null ? request.getEndDate() : entity.getEndDate();
        if (!start.equals(entity.getStartDate()) || (end != null && !end.equals(entity.getEndDate()))) {
            requireValidPeriod(start, end);
        }
        boolean extended = start.isBefore(entity.getStartDate())
                || (entity.getEndDate() != null && end.isAfter(entity.getEndDate()));
        if (extended) {
            UUID userId = entity.getUser().getId();
            if (overlappingStays(userId, start, end).stream().anyMatch(other -> !other.getId().equals(id))) {
                throw refused(PlacementFailureCode.STUDENT_ALREADY_ASSIGNED);
            }
            requirePlaceable(entity.getUser(), entity.getRoomNode(), start, end);
        }
        roomAssignmentMapper.updateRoomAssignmentFromRequest(entity, request);
        RoomAssignment saved = roomAssignmentRepository.save(entity);
        refreshOccupancy(Set.of(saved.getRoomNode().getId()));
        return roomAssignmentMapper.toDto(saved);
    }

    /** Erases an assignment entered by mistake; use {@link #moveOutUser} to end a real stay. */
    public void delete(UUID id) {
        occupancyLock.acquire();
        RoomAssignment entity = findAssignment(id);
        UUID roomId = entity.getRoomNode().getId();
        roomAssignmentRepository.delete(entity);
        refreshOccupancy(Set.of(roomId));
    }

    /** Ends the student's current stay now and cancels bookings that have not started. */
    public void moveOutUser(UUID userId) {
        occupancyLock.acquire();
        LocalDateTime now = now();
        List<RoomAssignment> open = roomAssignmentRepository.findCurrentByUserIdAt(userId, now);
        open.forEach(stay -> close(stay, now));
        refreshOccupancy(roomIdsOf(open));
    }

    @Transactional(readOnly = true)
    public List<RoomAssignmentResponseDto> list() {
        return roomAssignmentRepository.findAll().stream().map(roomAssignmentMapper::toDto).toList();
    }

    /**
     * Moves the student into the room: ends the stays overlapping the new period and records the new
     * one. Repeating a request for the room the student already occupies at the start date changes
     * nothing and returns that stay, so retries never duplicate history.
     *
     * @param request user and room are required; a null start date means now, a null end date means
     *                open-ended
     * @return the stay in the requested room
     * @throws ValidationException when required values are missing or the placement is refused; the
     *         current stay is then left untouched
     */
    public RoomAssignmentResponseDto assignManual(RoomAssignmentRequest request) {
        requireUserAndRoom(request);
        occupancyLock.acquire();
        User user = findUser(request.getUserId());
        BuildingNode room = findRoom(request.getRoomNodeId());
        return move(request, user, room);
    }

    /**
     * Picks a room among those satisfying every mandatory condition and moves the student there. A
     * friend's room is preferred, then habit compatibility or the emptiest room; only these
     * preferences are ever given up.
     *
     * @param userId    student to place
     * @param startDate null means now
     * @param endDate   null means open-ended
     * @return the stay in the chosen room, which is the existing one when the current room is chosen
     * @throws ValidationException {@code NO_ELIGIBLE_ROOM}, with how many rooms failed each condition
     */
    public RoomAssignmentResponseDto assignAuto(UUID userId, LocalDateTime startDate, LocalDateTime endDate,
            String assignedBy, String contractUrl, String notes) {
        occupancyLock.acquire();
        User user = findUser(userId);
        LocalDateTime start = startDate != null ? startDate : now();
        requireValidPeriod(start, endDate);

        List<BuildingNode> rooms = buildingNodeRepository.findAssignableRooms();
        Map<UUID, List<RoomAssignment>> staysByRoom = otherStaysByRoom(
                rooms.stream().map(BuildingNode::getId).toList(), userId, start, endDate);

        Map<PlacementFailureCode, Integer> refusals = new TreeMap<>();
        List<BuildingNode> eligible = rooms.stream()
                .filter(room -> {
                    Optional<PlacementFailureCode> refusal = placementPolicy.refusal(room, user.getGender(),
                            staysByRoom.getOrDefault(room.getId(), List.of()), start, endDate);
                    refusal.ifPresent(code -> refusals.merge(code, 1, Integer::sum));
                    return refusal.isEmpty();
                })
                .toList();
        if (eligible.isEmpty()) {
            throw noEligibleRoom(refusals);
        }

        StudentProfile profile = studentProfileRepository.findByUserId(userId).orElse(null);
        BuildingNode chosen = friendRoom(profile, eligible)
                .orElseGet(() -> preferenceRanker.best(eligible, profile, staysByRoom, profilesOf(staysByRoom)));

        return move(RoomAssignmentRequest.builder()
                .userId(userId)
                .roomNodeId(chosen.getId())
                .startDate(start)
                .endDate(endDate)
                .assignedBy(assignedBy)
                .contractUrl(contractUrl)
                .notes(notes)
                .build(), user, chosen);
    }

    /**
     * Tells whether {@link #assignManual} would accept the student, without changing anything. The
     * answer is only guaranteed to hold within a transaction that already holds
     * {@link RoomOccupancyLock}.
     *
     * @param end null means open-ended
     * @return the failing condition, or empty when the placement is acceptable
     */
    public Optional<PlacementFailureCode> findRefusal(UUID userId, UUID roomId,
                                                      LocalDateTime start, LocalDateTime end) {
        return refusalFor(findUser(userId), findRoom(roomId), start, end);
    }

    private RoomAssignmentResponseDto move(RoomAssignmentRequest request, User user, BuildingNode room) {
        LocalDateTime start = request.getStartDate() != null ? request.getStartDate() : now();
        requireValidPeriod(start, request.getEndDate());
        List<RoomAssignment> overlapping = overlappingStays(user.getId(), start, request.getEndDate());
        Optional<RoomAssignment> alreadyThere = overlapping.stream()
                .filter(stay -> stay.getRoomNode().getId().equals(room.getId()))
                .filter(stay -> !stay.getStartDate().isAfter(start))
                .findFirst();
        if (alreadyThere.isEmpty()) {
            requirePlaceable(user, room, start, request.getEndDate());
        }

        List<RoomAssignment> replaced = overlapping.stream()
                .filter(stay -> alreadyThere.map(kept -> !kept.getId().equals(stay.getId())).orElse(true))
                .toList();
        replaced.forEach(stay -> close(stay, start));
        refreshOccupancy(roomIdsOf(replaced));

        return roomAssignmentMapper.toDto(
                alreadyThere.orElseGet(() -> openStay(request, user, room, start)));
    }

    private RoomAssignment openStay(RoomAssignmentRequest request, User user, BuildingNode room,
                                    LocalDateTime start) {
        RoomAssignment entity = roomAssignmentMapper.toEntity(request);
        entity.setStartDate(start);
        roomAssignmentMapper.attachRelations(entity, user, room);
        RoomAssignment saved = roomAssignmentRepository.save(entity);
        refreshOccupancy(Set.of(room.getId()));
        return saved;
    }

    private void close(RoomAssignment stay, LocalDateTime replacedFrom) {
        LocalDateTime now = now();
        if (stay.getStartDate().isAfter(now) && !stay.getStartDate().isBefore(replacedFrom)) {
            // Never lived in: keep the record, but as an empty period that no query treats as active.
            stay.setStartDate(now);
            stay.setEndDate(now);
            stay.setNotes(stay.getNotes() == null
                    ? CANCELLED_BEFORE_START_NOTE
                    : stay.getNotes() + " | " + CANCELLED_BEFORE_START_NOTE);
        } else {
            stay.setEndDate(replacedFrom.isAfter(stay.getStartDate()) ? replacedFrom : stay.getStartDate());
        }
        roomAssignmentRepository.save(stay);
    }

    /** The student's stays that have not ended and intersect {@code [start, end)}. */
    private List<RoomAssignment> overlappingStays(UUID userId, LocalDateTime start, LocalDateTime end) {
        return roomAssignmentRepository.findCurrentByUserIdAt(userId, now()).stream()
                .filter(stay -> end == null || stay.getStartDate().isBefore(end))
                .filter(stay -> stay.getEndDate() == null || stay.getEndDate().isAfter(start))
                .toList();
    }

    private Optional<PlacementFailureCode> refusalFor(User user, BuildingNode room,
                                                      LocalDateTime start, LocalDateTime end) {
        List<RoomAssignment> others = otherStaysByRoom(List.of(room.getId()), user.getId(), start, end)
                .getOrDefault(room.getId(), List.of());
        return placementPolicy.refusal(room, user.getGender(), others, start, end);
    }

    private void requirePlaceable(User user, BuildingNode room, LocalDateTime start, LocalDateTime end) {
        refusalFor(user, room, start, end).ifPresent(code -> {
            throw refused(code);
        });
    }

    private Map<UUID, List<RoomAssignment>> otherStaysByRoom(List<UUID> roomIds, UUID excludedUserId,
                                                             LocalDateTime start, LocalDateTime end) {
        if (roomIds.isEmpty()) {
            return Map.of();
        }
        return roomAssignmentRepository.findOverlappingByRoomIds(roomIds, start, end).stream()
                .filter(stay -> !stay.getUser().getId().equals(excludedUserId))
                .collect(Collectors.groupingBy(stay -> stay.getRoomNode().getId()));
    }

    private Optional<BuildingNode> friendRoom(StudentProfile profile, List<BuildingNode> eligible) {
        if (profile == null || !FRIEND_PREFERENCE.equalsIgnoreCase(profile.getRoommatePreference())
                || profile.getFriendStudentId() == null || profile.getFriendStudentId().isBlank()) {
            return Optional.empty();
        }
        return studentProfileRepository.findByStudentCode(profile.getFriendStudentId())
                .flatMap(friend -> roomAssignmentRepository
                        .findCurrentByUserIdAt(friend.getUser().getId(), now()).stream()
                        .findFirst())
                .flatMap(stay -> eligible.stream()
                        .filter(room -> room.getId().equals(stay.getRoomNode().getId()))
                        .findFirst());
    }

    private Map<UUID, StudentProfile> profilesOf(Map<UUID, List<RoomAssignment>> staysByRoom) {
        List<UUID> residentIds = staysByRoom.values().stream()
                .flatMap(List::stream)
                .map(stay -> stay.getUser().getId())
                .distinct()
                .toList();
        if (residentIds.isEmpty()) {
            return Map.of();
        }
        return studentProfileRepository.findByUser_IdIn(residentIds).stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p, (first, second) -> first));
    }

    private void refreshOccupancy(Set<UUID> roomIds) {
        if (!roomIds.isEmpty()) {
            buildingNodeRepository.refreshOccupancy(roomIds, now());
        }
    }

    private Set<UUID> roomIdsOf(List<RoomAssignment> stays) {
        return stays.stream()
                .map(stay -> stay.getRoomNode().getId())
                .collect(Collectors.toCollection(HashSet::new));
    }

    /** Assignment dates are stored as wall-clock time of the server's zone. */
    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ZoneId.systemDefault());
    }

    private RoomAssignment findAssignment(UUID id) {
        return roomAssignmentRepository.findById(id)
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.RESOURCE_NOT_FOUND, "RoomAssignment", id));
    }

    private User findUser(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.RESOURCE_NOT_FOUND, "User", id));
    }

    private BuildingNode findRoom(UUID id) {
        return buildingNodeRepository.findById(id)
                .orElseThrow(() -> ExceptionFactory.notFound(ErrorCode.RESOURCE_NOT_FOUND, "BuildingNode", id));
    }

    private void requireUserAndRoom(RoomAssignmentRequest request) {
        if (request == null || request.getUserId() == null || request.getRoomNodeId() == null) {
            throw ExceptionFactory.validation(List.of(new ValidationException.FieldError(
                    "userId/roomNodeId", "userId and roomNodeId are required", null)));
        }
    }

    private void requireValidPeriod(LocalDateTime start, LocalDateTime end) {
        if (end != null && !end.isAfter(start)) {
            throw refused(PlacementFailureCode.INVALID_PERIOD);
        }
    }

    private ValidationException refused(PlacementFailureCode code) {
        return ExceptionFactory.validation(List.of(
                new ValidationException.FieldError(code.getField(), code.getMessage(), code.name())));
    }

    private ValidationException noEligibleRoom(Map<PlacementFailureCode, Integer> refusals) {
        PlacementFailureCode code = PlacementFailureCode.NO_ELIGIBLE_ROOM;
        String detail = refusals.entrySet().stream()
                .map(entry -> entry.getKey() + ": " + entry.getValue() + " phòng")
                .collect(Collectors.joining(", "));
        String message = detail.isEmpty() ? code.getMessage() : code.getMessage() + " (" + detail + ")";
        log.warn("Automatic assignment found no eligible room: {}", refusals);
        return ExceptionFactory.validation(List.of(
                new ValidationException.FieldError(code.getField(), message, code.name())));
    }
}
