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
    enum Metric { FIRST_NOTICE, CREATED_TO_FIRST_NOTICE, FIRST_TICKET_TO_NOTICE, UPDATE_PROMISES, RESTORE }

    record DurationMetric(Double medianSeconds, long sampleCount) {}
    record Promises(long met, long missed, Double rate, long eligibleCount) {}
    record NoticeCount(DeliveryChannel channel, DeliveryStatus status, long count) {}
    record Metrics(Instant asOf, long incidentCount, long cancelledCount, DurationMetric firstNotice,
                   DurationMetric firstTicketToNotice, Promises updatePromises, DurationMetric restore,
                   long notifiedResidentCount, List<NoticeCount> notices, DurationMetric createdToFirstNotice,
                   Long affectedResidentCount, long affectedResidentSampleCount, long readResidentCount) {}

    record MetricRecord(UUID incidentId, String code, Status status, UUID updateId, Instant startAt, Instant endAt,
                        Instant dueAt, Double seconds, boolean included, String reason, Integer affectedResidentCount) {}

    private final NamedParameterJdbcTemplate jdbc;
    private final BuildingNodeService buildings;
    private final Clock clock;

    public Metrics summary(Instant from, Instant to, Instant asOf, Type type, UUID area) {
        Instant now = cutoff(asOf);
        Cohort cohort = cohort(from, to, type, area, now);
        var incidents = incidentTimes(cohort);
        long cancelled = incidents.stream().filter(i -> i.status() == Status.CANCELLED).count();
        List<MetricRecord> promises = promises(cohort, now);
        long met = promises.stream().filter(record -> "MET".equals(record.reason())).count();
        long measured = promises.stream().filter(MetricRecord::included).count();
        List<NoticeCount> notices = jdbc.query(cohort.query("""
                SELECT n.channel, n.status, COUNT_BIG(*) AS count
                FROM incident_notices n JOIN cohort c ON c.id = n.incident_id
                WHERE c.report_status <> 'CANCELLED' AND n.created_at <= :asOf
                GROUP BY n.channel, n.status ORDER BY n.channel, n.status
                """), cohort.args(), (rs, row) -> new NoticeCount(
                enumeration(rs, "channel", DeliveryChannel.class), enumeration(rs, "status", DeliveryStatus.class),
                rs.getLong("count")));
        var audience = jdbc.queryForObject(cohort.query("""
                SELECT COUNT_BIG(DISTINCT n.user_id) AS recipients,
                       COUNT_BIG(DISTINCT CASE WHEN n.read_at <= :asOf THEN n.user_id END) AS readers
                FROM incident_notices n JOIN cohort c ON c.id = n.incident_id
                WHERE c.report_status <> 'CANCELLED' AND n.created_at <= :asOf
                """), cohort.args(), (rs, row) -> new NoticeAudience(rs.getLong("recipients"), rs.getLong("readers")));
        var affected = incidents.stream().filter(i -> i.status() != Status.CANCELLED && i.affectedResidents() != null)
                .mapToInt(IncidentTimes::affectedResidents).summaryStatistics();
        return new Metrics(now, incidents.size(), cancelled, median(incidents, Metric.FIRST_NOTICE),
                median(incidents, Metric.FIRST_TICKET_TO_NOTICE),
                new Promises(met, measured - met, measured == 0 ? null : (double) met / measured, measured),
                median(incidents, Metric.RESTORE), audience.recipients(), notices,
                median(incidents, Metric.CREATED_TO_FIRST_NOTICE), affected.getCount() == 0 ? null : affected.getSum(),
                affected.getCount(), audience.readers());
    }

    public Page<MetricRecord> records(Instant from, Instant to, Instant asOf, Type type, UUID area, Metric metric, PageRequest page) {
        Instant now = cutoff(asOf);
        Cohort cohort = cohort(from, to, type, area, now);
        List<MetricRecord> records = metric == Metric.UPDATE_PROMISES
                ? promises(cohort, now)
                : incidentTimes(cohort).stream().map(i -> durationRecord(metric, i)).toList();
        int start = (int) Math.min(records.size(), page.getOffset());
        int end = (int) Math.min(records.size(), (long) start + page.getPageSize());
        return new PageImpl<>(records.subList(start, end), page, records.size());
    }

    private Instant cutoff(Instant asOf) {
        Instant now = clock.instant();
        if (asOf != null && asOf.isAfter(now)) throw invalid("asOf cannot be in the future");
        return asOf == null ? now : asOf;
    }

    private Cohort cohort(Instant from, Instant to, Type type, UUID area, Instant now) {
        if (!require(from, "from").isBefore(require(to, "to"))) {
            throw invalid("from must be before to");
        }
        var args = params("from", from, "to", to, "type", type, "asOf", now);
        String sql = """
                SELECT i.*, COALESCE(snapshot.status_snapshot, i.status) AS report_status
                FROM incidents i OUTER APPLY (
                    SELECT TOP (1) u.status_snapshot FROM incident_updates u
                    WHERE u.incident_id = i.id AND u.occurred_at <= :asOf ORDER BY u.sequence DESC
                ) snapshot
                WHERE i.created_at >= :from AND i.created_at < :to AND i.created_at <= :asOf
                """;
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
                SELECT c.id, c.code, c.report_status, c.created_at, c.detected_at,
                       CASE WHEN c.report_status = 'RESTORED' THEN restoration.restored_at END AS restored_at,
                       o.id AS update_id, o.occurred_at AS opened_at, o.affected_resident_count, earlier.first_ticket_at
                FROM cohort c
                OUTER APPLY (
                    SELECT TOP (1) u.id, u.occurred_at, u.affected_resident_count FROM incident_updates u
                    WHERE u.incident_id = c.id AND u.visibility = 'PUBLIC' AND u.occurred_at <= :asOf
                    ORDER BY u.sequence
                ) o
                OUTER APPLY (
                    SELECT MAX(u.occurred_at) AS restored_at FROM incident_updates u
                    WHERE u.incident_id = c.id AND u.kind = 'RESTORED' AND u.occurred_at <= :asOf
                ) restoration
                OUTER APPLY (
                    SELECT MIN(t.created_at) AS first_ticket_at
                    FROM incident_ticket_links l JOIN tickets t ON t.id = l.ticket_id
                    WHERE l.incident_id = c.id AND l.linked_at <= :asOf
                      AND (l.unlinked_at IS NULL OR l.unlinked_at > :asOf)
                ) earlier
                ORDER BY c.created_at DESC, c.id
                """), cohort.args(), (rs, row) -> new IncidentTimes(uuid(rs, "id"), rs.getString("code"),
                enumeration(rs, "report_status", Status.class), instant(rs, "created_at"), instant(rs, "detected_at"),
                rs.getTimestamp("first_ticket_at") == null ? null
                        : rs.getTimestamp("first_ticket_at").toLocalDateTime().atZone(ZoneId.systemDefault()).toInstant(),
                uuid(rs, "update_id"), instant(rs, "opened_at"), instant(rs, "restored_at"),
                rs.getObject("affected_resident_count", Integer.class)));
    }

    private List<MetricRecord> promises(Cohort cohort, Instant now) {
        return jdbc.query(cohort.query("""
                , public_updates AS (
                    SELECT c.id AS incident_id, c.code, c.report_status, u.id, u.sequence, u.occurred_at, u.next_update_due_at,
                           LEAD(u.occurred_at) OVER (PARTITION BY c.id ORDER BY u.sequence) AS published_at
                    FROM cohort c JOIN incident_updates u ON u.incident_id = c.id
                    WHERE u.visibility = 'PUBLIC' AND u.occurred_at <= :asOf
                )
                SELECT * FROM public_updates WHERE next_update_due_at IS NOT NULL
                ORDER BY occurred_at DESC, incident_id, sequence DESC
                """), cohort.args(), (rs, row) -> {
            Status status = enumeration(rs, "report_status", Status.class);
            Instant due = instant(rs, "next_update_due_at");
            Instant next = instant(rs, "published_at");
            String reason = promiseReason(status, due, next, now);
            boolean included = !reason.equals("CANCELLED") && !reason.equals("PENDING");
            return new MetricRecord(uuid(rs, "incident_id"), rs.getString("code"), status, uuid(rs, "id"),
                    instant(rs, "occurred_at"), next, due, null, included, reason, null);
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
        Instant start = switch (metric) {
            case FIRST_TICKET_TO_NOTICE -> i.firstTicket();
            case CREATED_TO_FIRST_NOTICE -> i.created();
            default -> i.detected();
        };
        Instant end = metric == Metric.RESTORE ? i.restored() : i.opened();
        if (metric == Metric.FIRST_TICKET_TO_NOTICE && start != null && end != null && !start.isBefore(end)) {
            start = null;
        }
        String reason;
        if (i.status() == Status.CANCELLED) reason = "CANCELLED";
        else if (end == null) reason = metric == Metric.RESTORE ? "NOT_RESTORED" : "NO_PUBLIC_NOTICE";
        else if (start == null) reason = "NO_EARLIER_LINKED_TICKET";
        else if (end.isBefore(start)) reason = "INCONSISTENT_TIMESTAMPS";
        else reason = "INCLUDED";
        boolean included = reason.equals("INCLUDED");
        boolean firstNotice = metric == Metric.FIRST_NOTICE || metric == Metric.CREATED_TO_FIRST_NOTICE;
        Duration elapsed = included ? Duration.between(start, end) : null;
        return new MetricRecord(i.id(), i.code(), i.status(), firstNotice ? i.updateId() : null, start, end, null,
                elapsed == null ? null : elapsed.getSeconds() + elapsed.getNano() / 1_000_000_000.0, included, reason,
                firstNotice && i.status() != Status.CANCELLED ? i.affectedResidents() : null);
    }

    private record IncidentTimes(UUID id, String code, Status status, Instant created, Instant detected, Instant firstTicket,
                                 UUID updateId, Instant opened, Instant restored, Integer affectedResidents) {}
    private record NoticeAudience(long recipients, long readers) {}

    private record Cohort(String select, MapSqlParameterSource args) {
        String query(String query) {
            return "WITH cohort AS (" + select + ") " + query;
        }
    }
}
