package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.service.BuildingNodeService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;
import static com.example.DormlyBackend.incident.IncidentInput.*;
import static com.example.DormlyBackend.incident.IncidentStore.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class IncidentMetrics {
    enum Metric { FIRST_NOTICE, FIRST_TICKET_TO_NOTICE, UPDATE_PROMISES, RESTORE }

    record DurationMetric(Double medianSeconds, long sampleCount) {}
    record Promises(long met, long missed, Double rate) {}
    record NoticeCount(DeliveryChannel channel, DeliveryStatus status, long count) {}
    record Metrics(Instant asOf, long incidentCount, long cancelledCount, DurationMetric firstNotice,
                   DurationMetric firstTicketToNotice, Promises updatePromises, DurationMetric restore,
                   long notifiedResidentCount, List<NoticeCount> notices) {}

    record MetricRecord(UUID incidentId, String code, Status status, UUID updateId, Instant startAt, Instant endAt,
                        Instant dueAt, Double seconds, boolean included, String reason) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final BuildingNodeService buildings;
    private final Clock clock;

    public Metrics summary(Instant from, Instant to, Type type, UUID area) {
        Instant now = clock.instant();
        Cohort cohort = cohort(from, to, type, area);
        var incidents = incidentTimes(cohort);
        long cancelled = incidents.stream().filter(i -> i.status() == Status.CANCELLED).count();
        List<MetricRecord> promises = promises(cohort, now);
        long met = promises.stream().filter(record -> "MET".equals(record.reason())).count();
        long measured = promises.stream().filter(MetricRecord::included).count();
        List<NoticeCount> notices = jdbc.query(cohort.query("""
                SELECT n.channel, n.status, COUNT_BIG(*) AS count
                FROM incident_notices n JOIN cohort c ON c.id = n.incident_id WHERE c.status <> 'CANCELLED'
                GROUP BY n.channel, n.status ORDER BY n.channel, n.status
                """), cohort.args(), (rs, row) -> new NoticeCount(
                enumeration(rs, "channel", DeliveryChannel.class), enumeration(rs, "status", DeliveryStatus.class),
                rs.getLong("count")));
        Long distinct = jdbc.queryForObject(cohort.query("""
                SELECT COUNT_BIG(DISTINCT n.user_id)
                FROM incident_notices n JOIN cohort c ON c.id = n.incident_id WHERE c.status <> 'CANCELLED'
                """), cohort.args(), Long.class);
        return new Metrics(now, incidents.size(), cancelled, median(incidents, Metric.FIRST_NOTICE),
                median(incidents, Metric.FIRST_TICKET_TO_NOTICE),
                new Promises(met, measured - met, measured == 0 ? null : (double) met / measured),
                median(incidents, Metric.RESTORE), distinct == null ? 0 : distinct, notices);
    }

    public Page<MetricRecord> records(Instant from, Instant to, Type type, UUID area, Metric metric, PageRequest page) {
        Instant now = clock.instant();
        Cohort cohort = cohort(from, to, type, area);
        List<MetricRecord> records = metric == Metric.UPDATE_PROMISES
                ? promises(cohort, now)
                : incidentTimes(cohort).stream().map(i -> durationRecord(metric, i)).toList();
        int start = (int) Math.min(records.size(), page.getOffset());
        int end = (int) Math.min(records.size(), (long) start + page.getPageSize());
        return new PageImpl<>(records.subList(start, end), page, records.size());
    }

    private Cohort cohort(Instant from, Instant to, Type type, UUID area) {
        if (!require(from, "from").isBefore(require(to, "to"))) {
            throw invalid("from must be before to");
        }
        var args = params("from", from, "to", to, "type", type);
        String sql = "SELECT i.* FROM incidents i WHERE i.created_at >= :from AND i.created_at < :to";
        if (type != null) {
            sql += " AND i.type = :type";
        }
        if (area != null) {
            sql += " AND " + areaPredicate(IncidentService.filterScope(area, buildings.hierarchy()), args);
        }
        return new Cohort(sql, args);
    }

    private List<IncidentTimes> incidentTimes(Cohort cohort) {
        return jdbc.query(cohort.query("""
                SELECT c.id, c.code, c.status, c.detected_at, c.restored_at, o.occurred_at AS opened_at,
                       earlier.first_ticket_at
                FROM cohort c
                JOIN incident_updates o ON o.incident_id = c.id AND o.kind = 'OPENED'
                OUTER APPLY (
                    SELECT MIN(t.created_at) AS first_ticket_at
                    FROM incident_ticket_links l JOIN tickets t ON t.id = l.ticket_id
                    WHERE l.incident_id = c.id AND l.unlinked_at IS NULL
                ) earlier
                ORDER BY c.created_at DESC, c.id
                """), cohort.args(), (rs, row) -> new IncidentTimes(uuid(rs, "id"), rs.getString("code"),
                enumeration(rs, "status", Status.class), instant(rs, "detected_at"),
                rs.getTimestamp("first_ticket_at") == null ? null
                        : rs.getTimestamp("first_ticket_at").toLocalDateTime().atZone(ZoneId.systemDefault()).toInstant(),
                instant(rs, "opened_at"), instant(rs, "restored_at")));
    }

    private List<MetricRecord> promises(Cohort cohort, Instant now) {
        return jdbc.query(cohort.query("""
                , public_updates AS (
                    SELECT c.id AS incident_id, c.code, c.status, u.id, u.sequence, u.occurred_at, u.next_update_due_at,
                           LEAD(u.occurred_at) OVER (PARTITION BY c.id ORDER BY u.sequence) AS published_at
                    FROM cohort c JOIN incident_updates u ON u.incident_id = c.id
                    WHERE u.visibility = 'PUBLIC'
                )
                SELECT * FROM public_updates WHERE next_update_due_at IS NOT NULL
                ORDER BY occurred_at DESC, incident_id, sequence DESC
                """), cohort.args(), (rs, row) -> {
            Status status = enumeration(rs, "status", Status.class);
            Instant due = instant(rs, "next_update_due_at");
            Instant next = instant(rs, "published_at");
            String reason = promiseReason(status, due, next, now);
            boolean included = !reason.equals("CANCELLED") && !reason.equals("PENDING");
            return new MetricRecord(uuid(rs, "incident_id"), rs.getString("code"), status, uuid(rs, "id"),
                    instant(rs, "occurred_at"), next, due, null, included, reason);
        });
    }

    private static String promiseReason(Status status, Instant due, Instant next, Instant now) {
        if (status == Status.CANCELLED) {
            return "CANCELLED";
        }
        if (next != null) {
            return next.isAfter(due) ? "LATE_UPDATE" : "MET";
        }
        return now.isAfter(due) ? "OVERDUE" : "PENDING";
    }

    private static DurationMetric median(List<IncidentTimes> times, Metric metric) {
        double[] samples = times.stream().map(i -> durationRecord(metric, i)).filter(MetricRecord::included)
                .mapToDouble(MetricRecord::seconds).sorted().toArray();
        int middle = samples.length / 2;
        Double median = samples.length == 0 ? null
                : samples.length % 2 == 1 ? samples[middle] : (samples[middle - 1] + samples[middle]) / 2.0;
        return new DurationMetric(median, samples.length);
    }

    private static MetricRecord durationRecord(Metric metric, IncidentTimes i) {
        Instant start = metric == Metric.FIRST_TICKET_TO_NOTICE ? i.firstTicket() : i.detected();
        Instant end = metric == Metric.RESTORE ? i.restored() : i.opened();
        if (metric == Metric.FIRST_TICKET_TO_NOTICE && start != null && !start.isBefore(end)) {
            start = null;
        }
        boolean included = i.status() != Status.CANCELLED && start != null && end != null;
        String reason = included ? "INCLUDED" : switch (i.status()) {
            case CANCELLED -> "CANCELLED";
            default -> start == null ? "NO_EARLIER_LINKED_TICKET" : "NOT_RESTORED";
        };
        return new MetricRecord(i.id(), i.code(), i.status(), null, start, end, null,
                included ? Duration.between(start, end).toMillis() / 1000.0 : null, included, reason);
    }

    private record IncidentTimes(UUID id, String code, Status status, Instant detected, Instant firstTicket,
                                 Instant opened, Instant restored) {}

    private record Cohort(String select, MapSqlParameterSource args) {
        String query(String query) {
            return "WITH cohort AS (" + select + ") " + query;
        }
    }
}
