package com.example.DormlyBackend.service.ticket;

import com.example.DormlyBackend.dto.request.TicketMetricsQuery;
import com.example.DormlyBackend.dto.response.TicketMetricRecordDto;
import com.example.DormlyBackend.dto.response.TicketMetricRecordDto.TicketMetricRecordDtoBuilder;
import com.example.DormlyBackend.dto.response.TicketMetricsResponseDto;
import com.example.DormlyBackend.dto.response.TicketMetricsResponseDto.*;
import com.example.DormlyBackend.entity.authentication.User;
import com.example.DormlyBackend.entity.ticket.Ticket;
import com.example.DormlyBackend.entity.ticket.TicketHistoryEvent;
import com.example.DormlyBackend.entity.ticket.TicketProcessingCycle;
import com.example.DormlyBackend.entity.ticket.TicketReopenRequest;
import com.example.DormlyBackend.enums.*;
import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.policy.ticket.TicketSlaRule;
import com.example.DormlyBackend.repository.TicketHistoryEventRepository;
import com.example.DormlyBackend.repository.TicketProcessingCycleRepository;
import com.example.DormlyBackend.repository.TicketReopenRequestRepository;
import com.example.DormlyBackend.repository.TicketRepository;
import com.example.DormlyBackend.repository.TicketSpecifications;
import com.example.DormlyBackend.service.BuildingNodeService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TicketMetricsService {

    private final TicketRepository ticketRepository;
    private final TicketProcessingCycleRepository cycleRepository;
    private final TicketHistoryEventRepository historyRepository;
    private final TicketReopenRequestRepository reopenRequestRepository;
    private final BuildingNodeService buildings;
    private final ObjectMapper json;
    private final Clock clock;

    public TicketMetricsResponseDto metrics(TicketMetricsQuery query, Instant asOfParam) {
        Report report = report(query, asOfParam);
        var response = report.rows(TicketMetric.FIRST_RESPONSE);
        var sla = report.rows(TicketMetric.TICKET_SLA);
        var rework = report.rows(TicketMetric.REWORK);
        return TicketMetricsResponseDto.builder()
                .asOf(report.asOf())
                .timezone("UTC")
                .filter(report.query())
                .firstResponse(duration(response, true))
                .firstResolution(duration(report.rows(TicketMetric.FIRST_RESOLUTION), false))
                .latestResolution(duration(report.rows(TicketMetric.LATEST_RESOLUTION), false))
                .responseSla(sla(report.rows(TicketMetric.RESPONSE_SLA)))
                .resolutionSla(sla(report.rows(TicketMetric.RESOLUTION_SLA)))
                .ticketSla(TicketSlaMetricDto.builder()
                        .eligibleTicketCount(included(sla))
                        .breachedTicketCount(breached(sla))
                        .breachRate(rate(breached(sla), included(sla)))
                        .obligationCount(sla.stream().mapToLong(TicketMetricRecordDto::getObligationCount).sum())
                        .breachedObligationCount(sla.stream().mapToLong(TicketMetricRecordDto::getBreachedObligationCount).sum())
                        .build())
                .rework(ReworkMetricDto.builder()
                        .eligibleTicketCount(included(rework))
                        .reworkTicketCount(breached(rework))
                        .reworkRate(rate(breached(rework), included(rework)))
                        .reworkEventCount(rework.stream().filter(TicketMetricRecordDto::isIncluded)
                                .mapToLong(row -> row.getCalculatedValue().longValue()).sum())
                        .build())
                .closedReopen(reopen(report.rows(TicketMetric.CLOSED_REOPEN)))
                .closure(closure(report.rows(TicketMetric.CLOSURE)))
                .backlog(backlog(report.rows(TicketMetric.BACKLOG)))
                .build();
    }

    public Page<TicketMetricRecordDto> records(TicketMetric metric, TicketMetricsQuery query, Instant asOfParam, Pageable pageable) {
        var records = report(query, asOfParam).rows(metric);
        int start = (int) Math.min(pageable.getOffset(), records.size());
        int end = (int) Math.min((long) start + pageable.getPageSize(), records.size());
        return new PageImpl<>(records.subList(start, end), pageable, records.size());
    }

    private Report report(TicketMetricsQuery query, Instant asOfParam) {
        Instant asOf = asOfParam == null ? clock.instant() : asOfParam;
        if (query == null) {
            query = new TicketMetricsQuery();
        }
        String cohort = query.getCohort() == null || query.getCohort().isBlank()
                ? "LIVE" : query.getCohort().toUpperCase(Locale.ROOT);
        TicketDataOrigin origin = switch (cohort) {
            case "LIVE" -> TicketDataOrigin.LIVE;
            case "DEMO" -> TicketDataOrigin.DEMO;
            default -> throw ExceptionFactory.business(ErrorCode.INVALID_REQUEST, "'cohort' must be LIVE or DEMO");
        };
        query.setCohort(cohort);
        query.setDataOrigin(origin);
        if (query.isUnassigned() && query.getAssigneeId() != null) {
            throw ExceptionFactory.business(ErrorCode.INVALID_REQUEST, "'assigneeId' and 'unassigned' are mutually exclusive");
        }

        Set<UUID> scope = query.getBuildingNodeId() == null ? null : buildings.getSubtreeNodeIds(query.getBuildingNodeId());
        Specification<Ticket> filters = TicketSpecifications.filter(null, query.getPriority(), query.getCategory(),
                null, null, query.getAssigneeId(), false, null, null, scope, null, null, asOf, null);
        boolean unassigned = query.isUnassigned();
        filters = filters.and((root, ignored, builder) -> {
            var dataOrigin = root.get("dataOrigin");
            var originFilter = origin == TicketDataOrigin.DEMO ? builder.equal(dataOrigin, origin)
                    : dataOrigin.in(TicketDataOrigin.LIVE, TicketDataOrigin.LEGACY_UNKNOWN);
            return unassigned ? builder.and(originFilter, builder.isEmpty(root.get("assignees"))) : originFilter;
        });
        List<Ticket> tickets = ticketRepository.findAll(filters);
        Map<UUID, List<TicketProcessingCycle>> cycles = new HashMap<>();
        Map<UUID, List<TicketHistoryEvent>> events = new HashMap<>();
        Map<UUID, List<TicketReopenRequest>> requests = new HashMap<>();
        // SQL Server allows at most 2,100 parameters per statement.
        for (int start = 0; start < tickets.size(); start += 500) {
            List<UUID> ids = tickets.subList(start, Math.min(start + 500, tickets.size())).stream()
                    .map(Ticket::getId).toList();
            cycleRepository.findByTicketIdInOrderByCycleNoAsc(ids).forEach(cycle ->
                    cycles.computeIfAbsent(cycle.getTicket().getId(), id -> new ArrayList<>()).add(cycle));
            historyRepository.findByTicketIdInAndOccurredAtLessThanEqualOrderBySequenceAsc(ids, asOf).forEach(event ->
                    events.computeIfAbsent(event.getTicket().getId(), id -> new ArrayList<>()).add(event));
            reopenRequestRepository.findByTicketIdInAndRequestedAtLessThanEqual(ids, asOf).forEach(request ->
                    requests.computeIfAbsent(request.getTicket().getId(), id -> new ArrayList<>()).add(request));
        }
        List<Facts> facts = tickets.stream().map(ticket -> facts(ticket, cycles.getOrDefault(ticket.getId(), List.of()),
                        events.getOrDefault(ticket.getId(), List.of()), requests.getOrDefault(ticket.getId(), List.of()),
                        asOf, asOfParam != null))
                .sorted(Comparator.comparing((Facts fact) -> fact.ticket().getCode()).thenComparing(fact -> fact.ticket().getId()))
                .toList();
        return new Report(query, asOf, facts);
    }

    private Facts facts(Ticket ticket, List<TicketProcessingCycle> cycles, List<TicketHistoryEvent> events,
                        List<TicketReopenRequest> requests, Instant asOf, boolean historical) {
        Instant created = events.stream().filter(event -> "CREATED".equals(event.getType()))
                .map(TicketHistoryEvent::getOccurredAt).findFirst().orElse(null);
        if (created == null) {
            boolean imported = cycles.stream().anyMatch(TicketProcessingCycle::isLegacyImported)
                    || events.stream().anyMatch(event -> "LEGACY_CLOSURE_IMPORTED".equals(event.getType()))
                    || ticket.getResponseOutcome() == TicketResponseOutcome.LEGACY_UNKNOWN
                    || ticket.getDataOrigin() == TicketDataOrigin.LEGACY_UNKNOWN;
            created = imported || ticket.getPhase3EnabledAt() == null
                    ? ticket.getAuditMetaData().getCreatedAt().atZone(ZoneId.systemDefault()).toInstant()
                    : ticket.getPhase3EnabledAt();
        }
        TicketStatus status = ticket.getStatus();
        if (historical) {
            status = events.stream().filter(event -> event.getToStatus() != null
                            && event.getToStatus() != event.getFromStatus()
                            && !"LEGACY_CLOSURE_IMPORTED".equals(event.getType()))
                    .max(Comparator.comparingLong(TicketHistoryEvent::getSequence))
                    .map(TicketHistoryEvent::getToStatus).orElse(null);
            var updated = ticket.getAuditMetaData().getUpdatedAt();
            if (updated == null) updated = ticket.getAuditMetaData().getCreatedAt();
            if (status == null && !updated.atZone(ZoneId.systemDefault()).toInstant().isAfter(asOf)) {
                status = ticket.getStatus();
            }
        }
        List<Closure> closures = events.stream().filter(event -> event.getToStatus() == TicketStatus.CLOSED)
                .filter(event -> switch (event.getType()) {
                    case "STUDENT_CONFIRMED", "AUTO_CLOSED", "ADMIN_CLOSED", "STATUS_CHANGED" -> true;
                    default -> false;
                })
                .map(event -> new Closure(event, closureId(event), closeReason(event)))
                .toList();
        Set<Instant> resolutions = new TreeSet<>();
        cycles.stream().filter(cycle -> !cycle.isLegacyImported()).map(TicketProcessingCycle::getResolvedAt)
                .filter(time -> observed(time, asOf)).forEach(resolutions::add);
        Stream.of(ticket.getFirstResolvedAt(), ticket.getLatestResolvedAt())
                .filter(time -> observed(time, asOf)).forEach(resolutions::add);
        return new Facts(ticket, created, status, cycles, events, requests, closures,
                observed(ticket.getFirstResponseAt(), asOf) ? ticket.getFirstResponseAt() : null,
                resolutions.stream().findFirst().orElse(null), resolutions.stream().reduce((a, b) -> b).orElse(null));
    }

    private UUID closureId(TicketHistoryEvent event) {
        if (event.getPayload() != null && !event.getPayload().isBlank()) {
            try {
                String id = json.readTree(event.getPayload()).path("closureEventId").asText();
                if (!id.isBlank()) {
                    return UUID.fromString(id);
                }
            } catch (JsonProcessingException | IllegalArgumentException ignored) {
                // Older events may have no logical anchor in the payload.
            }
        }
        return event.getId();
    }

    private static TicketCloseReason closeReason(TicketHistoryEvent event) {
        String mode = "STATUS_CHANGED".equals(event.getType()) ? event.getNote() : event.getType();
        if ("STUDENT_CONFIRMED".equals(mode)) return TicketCloseReason.STUDENT_CONFIRMED;
        if ("AUTO_CLOSED".equals(mode)) return TicketCloseReason.AUTO_CLOSED;
        if ("ADMIN_CLOSED".equals(mode)) return TicketCloseReason.ADMIN_CLOSED;
        return TicketCloseReason.LEGACY_UNKNOWN;
    }

    private record Facts(Ticket ticket, Instant created, TicketStatus status, List<TicketProcessingCycle> cycles,
                         List<TicketHistoryEvent> events, List<TicketReopenRequest> requests, List<Closure> closures,
                         Instant response, Instant firstResolution, Instant latestResolution) {}
    private record Closure(TicketHistoryEvent event, UUID id, TicketCloseReason reason) {}

    private record Report(TicketMetricsQuery query, Instant asOf, List<Facts> facts) {
        List<TicketMetricRecordDto> rows(TicketMetric metric) {
            return facts.stream().flatMap(fact -> rows(metric, fact)).toList();
        }

        private Stream<TicketMetricRecordDto> rows(TicketMetric metric, Facts fact) {
            return switch (metric) {
                case RESOLUTION_SLA -> resolutionObligations(fact);
                case CLOSURE, CLOSED_REOPEN -> fact.closures().stream()
                        .filter(closure -> inRange(closure.event().getOccurredAt()))
                        .map(closure -> closureRow(fact, closure, metric == TicketMetric.CLOSED_REOPEN));
                default -> inRange(fact.created()) ? Stream.of(switch (metric) {
                    case FIRST_RESPONSE -> durationRow(row(fact).respondedAt(fact.response()), fact.created(), fact.response(), "NO_RESPONSE");
                    case FIRST_RESOLUTION -> durationRow(row(fact).resolvedAt(fact.firstResolution()), fact.created(), fact.firstResolution(), "UNRESOLVED");
                    case LATEST_RESOLUTION -> durationRow(row(fact).resolvedAt(fact.latestResolution()), fact.created(), fact.latestResolution(), "UNRESOLVED");
                    case RESPONSE_SLA -> responseObligation(fact);
                    case TICKET_SLA -> ticketSlaRow(fact);
                    case REWORK -> reworkRow(fact);
                    case BACKLOG -> backlogRow(fact);
                    default -> throw new IllegalArgumentException("Unexpected ticket metric " + metric);
                }) : Stream.empty();
            };
        }

        private boolean inRange(Instant time) {
            return observed(time, asOf) && (query.getFrom() == null || !time.isBefore(query.getFrom()))
                    && (query.getTo() == null || time.isBefore(query.getTo()));
        }

        private TicketMetricRecordDto responseObligation(Facts fact) {
            Ticket ticket = fact.ticket();
            Instant rejected = ticket.getResponseOutcome() == TicketResponseOutcome.EXCLUDED_AT_END
                    ? ticket.getResponseEndedAt() : null;
            if (rejected == null && ticket.getStatus() == TicketStatus.REJECTED && ticket.getClosedAt() != null) {
                rejected = ticket.getClosedAt().toInstant(ZoneOffset.UTC);
            }
            return obligation(row(fact).respondedAt(fact.response()), ticket.getBaselineResponseDueAt(),
                    fact.response(), rejected);
        }

        private Stream<TicketMetricRecordDto> resolutionObligations(Facts fact) {
            return fact.cycles().stream().filter(cycle -> inRange(cycle.getOpenedAt()))
                    .map(cycle -> {
                        Instant resolved = observed(cycle.getResolvedAt(), asOf) ? cycle.getResolvedAt() : null;
                        Instant rejected = cycle.getEndOutcome() == TicketCycleOutcome.REJECTED ? cycle.getEndedAt() : null;
                        return obligation(row(fact).cycleId(cycle.getId()).openedAt(cycle.getOpenedAt()).resolvedAt(resolved),
                                cycle.isLegacyImported() ? null : cycle.getBaselineResolutionDueAt(), resolved, rejected);
                    });
        }

        private TicketMetricRecordDto obligation(TicketMetricRecordDtoBuilder row, Instant due, Instant completed, Instant rejected) {
            if (!observed(rejected, asOf)) rejected = null;
            String exclusion = null;
            if (due == null) {
                exclusion = "NO_BASELINE_DUE";
            } else if (due.isAfter(asOf)) {
                exclusion = "NOT_YET_DUE";
            } else if (completed == null && rejected != null && !rejected.isAfter(due)) {
                exclusion = "REJECTED_BEFORE_BASELINE";
            }
            Instant ended = completed != null ? completed : rejected;
            return row.baselineDueAt(due).endedAt(ended).included(exclusion == null).exclusionReason(exclusion)
                    .breached(exclusion == null && TicketSlaRule.isOverdue(due, ended, asOf)).build();
        }

        private TicketMetricRecordDto ticketSlaRow(Facts fact) {
            var obligations = Stream.concat(Stream.of(responseObligation(fact)), resolutionObligations(fact)).toList();
            long eligible = included(obligations);
            long breached = breached(obligations);
            return row(fact).included(eligible > 0).breached(breached > 0).obligationCount(eligible)
                    .breachedObligationCount(breached).exclusionReason(eligible == 0 ? "NO_ELIGIBLE_OBLIGATIONS" : null).build();
        }

        private TicketMetricRecordDto reworkRow(Facts fact) {
            Instant resolved = fact.firstResolution();
            var row = row(fact).resolvedAt(resolved);
            if (resolved == null) return row.exclusionReason("UNRESOLVED").build();
            Instant end = TicketSlaRule.confirmationDeadline(resolved);
            if (end.isAfter(asOf)) return row.exclusionReason("OBSERVATION_WINDOW_INCOMPLETE").build();
            long count = fact.events().stream().filter(e -> "REWORK_REQUESTED".equals(e.getType()))
                    .filter(e -> !e.getOccurredAt().isBefore(resolved) && !e.getOccurredAt().isAfter(end)).count();
            return row.included(true).breached(count > 0).calculatedValue((double) count).build();
        }

        private TicketMetricRecordDto closureRow(Facts fact, Closure closure, boolean measureReopen) {
            Instant closed = closure.event().getOccurredAt();
            var row = row(fact).closedAt(closed).closureId(closure.id()).cycleId(closure.event().getCycleId())
                    .closeReason(closure.reason());
            if (closure.reason() == TicketCloseReason.ADMIN_CLOSED) row.closeNote(closure.event().getNote());
            if (!measureReopen) return row.included(true).build();

            var request = fact.requests().stream()
                    .filter(r -> r.getClosureEventId().equals(closure.id()) || r.getClosureEventId().equals(closure.event().getId()))
                    .filter(r -> !r.getRequestedAt().isBefore(closed) && TicketSlaRule.mayRequestReopen(closed, r.getRequestedAt()))
                    .findFirst().orElse(null);
            if (request != null) row.reopenRequestId(request.getId()).reopenStatus(reopenStatus(request));
            if (closure.event().getFromStatus() != TicketStatus.RESOLVED || closure.reason() == TicketCloseReason.LEGACY_UNKNOWN) {
                return row.exclusionReason("UNVERIFIED_RESOLVED_CLOSURE").build();
            }
            if (closed.plus(TicketSlaRule.REOPEN_WINDOW_DURATION).isAfter(asOf)) {
                return row.exclusionReason("OBSERVATION_WINDOW_INCOMPLETE").build();
            }
            return row.included(true).breached(request != null).build();
        }

        private TicketReopenStatus reopenStatus(TicketReopenRequest request) {
            return observed(request.getReviewedAt(), asOf) ? request.getStatus() : TicketReopenStatus.PENDING;
        }

        private TicketMetricRecordDto backlogRow(Facts fact) {
            var row = row(fact).status(fact.status()).priority(fact.ticket().getPriority())
                    .buildingNodeId(fact.ticket().getBuildingNode() == null ? null : fact.ticket().getBuildingNode().getId())
                    .assigneeIds(fact.ticket().getAssignees().stream().map(User::getId).sorted().toList());
            if (fact.status() == null) return row.exclusionReason("STATUS_NOT_KNOWN_AT_CUTOFF").build();
            if (!fact.status().countsAsOpenWork()) {
                if (fact.status() == TicketStatus.CLOSED && fact.requests().stream()
                        .anyMatch(request -> reopenStatus(request) == TicketReopenStatus.PENDING)) {
                    row.reopenStatus(TicketReopenStatus.PENDING);
                }
                return row.exclusionReason("NOT_IN_BACKLOG").build();
            }
            Duration age = Duration.between(fact.created(), asOf);
            String bucket = age.toDays() < 1 ? "LT_1_DAY" : age.toDays() < 3 ? "DAYS_1_TO_3"
                    : age.toDays() < 7 ? "DAYS_3_TO_7" : "DAYS_7_PLUS";
            return row.included(true).ageBucket(bucket).calculatedValue(minutes(age)).build();
        }
    }

    private static boolean observed(Instant time, Instant asOf) {
        return time != null && !time.isAfter(asOf);
    }

    private static TicketMetricRecordDtoBuilder row(Facts fact) {
        return TicketMetricRecordDto.builder().ticketId(fact.ticket().getId()).ticketCode(fact.ticket().getCode())
                .createdAt(fact.created());
    }

    private static TicketMetricRecordDto durationRow(TicketMetricRecordDtoBuilder row, Instant start, Instant end, String missing) {
        if (end == null) return row.exclusionReason(missing).build();
        if (end.isBefore(start)) return row.exclusionReason("INCONSISTENT_TIMESTAMPS").build();
        return row.included(true).calculatedValue(minutes(Duration.between(start, end))).build();
    }

    private static double minutes(Duration elapsed) {
        return elapsed.toSeconds() / 60.0 + elapsed.getNano() / 60_000_000_000.0;
    }

    private static DurationMetricDto duration(List<TicketMetricRecordDto> rows, boolean response) {
        double[] values = rows.stream().filter(TicketMetricRecordDto::isIncluded)
                .mapToDouble(TicketMetricRecordDto::getCalculatedValue).sorted().toArray();
        int middle = values.length / 2;
        Double median = values.length == 0 ? null
                : values.length % 2 == 1 ? values[middle] : (values[middle - 1] + values[middle]) / 2.0;
        var dto = DurationMetricDto.builder().medianMinutes(median).sampleCount(values.length);
        if (response) dto.respondedCount((long) values.length).unrespondedCount((long) rows.size() - values.length);
        return dto.build();
    }

    private static long included(List<TicketMetricRecordDto> rows) {
        return rows.stream().filter(TicketMetricRecordDto::isIncluded).count();
    }

    private static long breached(List<TicketMetricRecordDto> rows) {
        return rows.stream().filter(TicketMetricRecordDto::isBreached).count();
    }

    private static Double rate(long numerator, long denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }

    private static SlaMetricDto sla(List<TicketMetricRecordDto> rows) {
        long eligible = included(rows);
        long breached = breached(rows);
        return SlaMetricDto.builder().eligibleCount(eligible).breachedCount(breached)
                .excludedCount(rows.size() - eligible).breachRate(rate(breached, eligible)).build();
    }

    private static ReopenMetricDto reopen(List<TicketMetricRecordDto> rows) {
        var eligible = rows.stream().filter(TicketMetricRecordDto::isIncluded).toList();
        var requested = eligible.stream().filter(TicketMetricRecordDto::isBreached).toList();
        var approved = requested.stream().filter(row -> row.getReopenStatus() == TicketReopenStatus.APPROVED).toList();
        long eligibleTickets = distinctTickets(eligible);
        long requestedTickets = distinctTickets(requested);
        long approvedTickets = distinctTickets(approved);
        return ReopenMetricDto.builder().eligibleClosureCount(eligible.size())
                .reopenRequestCount(requested.size()).approvedCount(approved.size())
                .pendingCount(requested.stream().filter(row -> row.getReopenStatus() == TicketReopenStatus.PENDING).count())
                .rejectedCount(requested.stream().filter(row -> row.getReopenStatus() == TicketReopenStatus.REJECTED).count())
                .distinctTicketCount(requestedTickets).eligibleTicketCount(eligibleTickets)
                .requestedTicketCount(requestedTickets).approvedTicketCount(approvedTickets)
                .reopenRate(rate(requestedTickets, eligibleTickets)).approvedReopenRate(rate(approvedTickets, eligibleTickets))
                .build();
    }

    private static long distinctTickets(List<TicketMetricRecordDto> rows) {
        return rows.stream().map(TicketMetricRecordDto::getTicketId).distinct().count();
    }

    private static ClosureMetricDto closure(List<TicketMetricRecordDto> rows) {
        var modes = rows.stream().collect(Collectors.groupingBy(TicketMetricRecordDto::getCloseReason, Collectors.counting()));
        return ClosureMetricDto.builder().totalClosures(rows.size()).distinctTicketCount(distinctTickets(rows))
                .studentConfirmedCount(modes.getOrDefault(TicketCloseReason.STUDENT_CONFIRMED, 0L))
                .autoClosedCount(modes.getOrDefault(TicketCloseReason.AUTO_CLOSED, 0L))
                .adminClosedCount(modes.getOrDefault(TicketCloseReason.ADMIN_CLOSED, 0L))
                .unknownCount(modes.getOrDefault(TicketCloseReason.LEGACY_UNKNOWN, 0L))
                .build();
    }

    private static BacklogMetricDto backlog(List<TicketMetricRecordDto> rows) {
        var work = rows.stream().filter(TicketMetricRecordDto::isIncluded).toList();
        Map<TicketPriority, Long> priorities = new EnumMap<>(TicketPriority.class);
        for (TicketPriority priority : TicketPriority.values()) priorities.put(priority, 0L);
        Map<String, Long> ages = new LinkedHashMap<>();
        for (String age : List.of("LT_1_DAY", "DAYS_1_TO_3", "DAYS_3_TO_7", "DAYS_7_PLUS")) ages.put(age, 0L);
        Map<UUID, Long> area = new HashMap<>();
        Map<UUID, Long> assignee = new HashMap<>();
        for (var row : work) {
            priorities.merge(row.getPriority(), 1L, Long::sum);
            ages.merge(row.getAgeBucket(), 1L, Long::sum);
            area.merge(row.getBuildingNodeId(), 1L, Long::sum);
            if (row.getAssigneeIds().isEmpty()) assignee.merge(null, 1L, Long::sum);
            for (UUID id : row.getAssigneeIds()) assignee.merge(id, 1L, Long::sum);
        }
        return BacklogMetricDto.builder()
                .openCount(work.stream().filter(row -> row.getStatus() == TicketStatus.OPEN).count())
                .inProgressCount(work.stream().filter(row -> row.getStatus() == TicketStatus.IN_PROGRESS).count())
                .byPriority(priorities).byAge(ages).byArea(groups(area)).byAssignee(groups(assignee))
                .unassignedCount(assignee.getOrDefault(null, 0L))
                .resolvedAwaitingConfirmationCount(rows.stream().filter(row -> row.getStatus() == TicketStatus.RESOLVED).count())
                .closedAwaitingReviewCount(rows.stream().filter(row -> row.getReopenStatus() == TicketReopenStatus.PENDING).count())
                .build();
    }

    private static List<BacklogGroup> groups(Map<UUID, Long> counts) {
        return counts.entrySet().stream().sorted(Map.Entry.comparingByKey(Comparator.nullsFirst(Comparator.naturalOrder())))
                .map(entry -> new BacklogGroup(entry.getKey(), entry.getValue())).toList();
    }
}
