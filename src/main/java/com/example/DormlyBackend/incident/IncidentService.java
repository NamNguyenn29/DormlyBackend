package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.service.BuildingNodeService;
import com.example.DormlyBackend.service.BuildingTree;
import com.example.DormlyBackend.util.CommandFingerprint;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static com.example.DormlyBackend.incident.IncidentApi.*;
import static com.example.DormlyBackend.incident.IncidentInput.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
class IncidentService {
    private static final UUID OPENING_RESOURCE = new UUID(0, 0);

    private final IncidentStore store;
    private final BuildingNodeService buildings;
    private final Clock clock;
    private final IncidentAudience audience;
    private final IncidentLinks links;

    @Transactional
    public Detail create(UUID actor, String key, Open request) {
        String keyHash = hashKey(key);
        String fingerprint = fingerprint("OPEN", request);
        store.lockOpening(actor);
        var existing = store.receipt(actor, OPENING_RESOURCE, keyHash);
        if (existing.isPresent()) {
            return detail(store.get(checkReceipt(existing.get(), fingerprint), false), buildings.hierarchy(), clock.instant(), true);
        }

        Instant now = clock.instant();
        Type type = require(request.type(), "type");
        Severity severity = require(request.severity(), "severity");
        String title = text(request.title(), 5, 200, "title");
        String message = text(request.message(), 10, 4000, "message");
        UUID ownerId = requireOwner(request.ownerId());
        Instant detected = require(request.detectedAt(), "detectedAt");
        if (detected.isAfter(now)) {
            throw invalid("detectedAt cannot be in the future");
        }
        checkSchedule(request.nextUpdateDueAt(), request.estimatedRestoreAt(), now);
        BuildingTree tree = buildings.hierarchy();
        List<Area> areas = normalizeAreas(request.areaNodeIds(), tree);
        Incident incident = new Incident(UUID.randomUUID(), store.nextCode(), type, severity, Status.INVESTIGATING,
                title, workaround(request.workaround()), ownerId, detected, request.nextUpdateDueAt(),
                request.estimatedRestoreAt(), null, null, 1, now);

        store.insert(incident, actor, now);
        store.replaceAreas(incident.id(), areas);
        publish(incident, Kind.OPENED, Visibility.PUBLIC, message, null, incident.status(), areas, tree, actor, now);
        store.saveReceipt(actor, OPENING_RESOURCE, keyHash, fingerprint, incident.id(), now);
        return detail(incident, tree, now, false);
    }

    public List<Person> ownerCandidates() {
        return store.ownerCandidates();
    }

    public Detail get(UUID id) {
        return detail(store.get(id, false), buildings.hierarchy(), clock.instant(), false);
    }

    public Page<Summary> list(List<Status> statuses, Type type, UUID area, UUID owner, Boolean overdue, PageRequest page) {
        Instant now = clock.instant();
        BuildingTree tree = buildings.hierarchy();
        return store.list(statuses, type, filterScope(area, tree), owner, overdue, now, page)
                .map(i -> new Summary(i.id(), i.code(), i.type(), i.severity(), i.status(), i.title(),
                        store.areas(i.id(), tree), store.owner(i.ownerId()).person(), i.nextUpdateDueAt(), i.overdue(now),
                        i.estimatedRestoreAt(), links.count(i.id()), i.createdAt()));
    }

    public Page<Update> timeline(UUID id, PageRequest page) {
        store.get(id, false);
        return store.timeline(id, page);
    }

    public Preview preview(PreviewRequest request) {
        BuildingTree tree = buildings.hierarchy();
        List<Area> areas = normalizeAreas(request.areaNodeIds(), tree);
        Set<UUID> scope = tree.subtree(areas.stream().map(Area::nodeId).toList());
        return new Preview(areas, scope.stream().filter(tree::isRoom).count(),
                audience.residents(scope, clock.instant()).size());
    }

    @Transactional
    public Detail postUpdate(UUID actor, UUID id, String key, PostUpdate request) {
        return change(actor, id, key, "UPDATE", request, request.expectedVersion(), context -> {
            Incident current = context.incident();
            String message = text(request.message(), 10, 4000, "message");
            Visibility visibility = require(request.visibility(), "visibility");
            if (visibility == Visibility.INTERNAL) {
                var updated = scheduled(current, current.status(), current.nextUpdateDueAt(), current.estimatedRestoreAt(),
                        current.workaround(), current.restoredAt(), current.cancelledAt());
                return new Change(updated, Kind.INTERNAL_NOTE, visibility, message, null, null, null);
            }
            IncidentLifecycle.requireOpen(current);
            var updated = openSchedule(current, current.status(), request.nextUpdateDueAt(), request.estimatedRestoreAt(),
                    request.workaround(), context.now());
            return new Change(updated, Kind.PROGRESS, visibility, message, null, null, null);
        });
    }

    @Transactional
    public Detail changeStatus(UUID actor, UUID id, String key, ChangeStatus request) {
        return change(actor, id, key, "STATUS", request, request.expectedVersion(), context -> {
            Incident current = context.incident();
            Status target = require(request.targetStatus(), "targetStatus");
            Kind kind = IncidentLifecycle.transition(current, target, context.now());
            String message = text(request.message(), 10, 4000, "message");
            Incident updated = target.isOpen()
                    ? openSchedule(current, target, request.nextUpdateDueAt(), request.estimatedRestoreAt(),
                        request.workaround(), context.now())
                    : scheduled(current, target, null, null, current.workaround(),
                        target == Status.RESTORED ? context.now() : null, target == Status.CANCELLED ? context.now() : null);
            return new Change(updated, kind, Visibility.PUBLIC, message, current.status(), target, null);
        });
    }

    @Transactional
    public Detail changeAreas(UUID actor, UUID id, String key, ChangeAreas request) {
        return change(actor, id, key, "AREAS", request, request.expectedVersion(), context -> {
            Incident current = context.incident();
            IncidentLifecycle.requireOpen(current);
            var areas = normalizeAreas(request.areaNodeIds(), context.tree());
            var updated = openSchedule(current, current.status(), request.nextUpdateDueAt(), request.estimatedRestoreAt(),
                    request.workaround(), context.now());
            return new Change(updated, Kind.AREA_CHANGED, Visibility.PUBLIC,
                    text(request.message(), 10, 4000, "message"), null, null, areas);
        });
    }

    @Transactional
    public Detail editDetails(UUID actor, UUID id, String key, EditDetails request) {
        return change(actor, id, key, "DETAILS", request, request.expectedVersion(), context -> {
            Incident current = context.incident();
            IncidentLifecycle.requireOpen(current);
            if (request.ownerId() == null && request.title() == null && request.severity() == null) {
                throw invalid("At least one of ownerId, title and severity is required");
            }
            var updated = new Incident(current.id(), current.code(), current.type(),
                    request.severity() == null ? current.severity() : request.severity(), current.status(),
                    request.title() == null ? current.title() : text(request.title(), 5, 200, "title"),
                    current.workaround(), request.ownerId() == null ? current.ownerId() : requireOwner(request.ownerId()),
                    current.detectedAt(), current.nextUpdateDueAt(), current.estimatedRestoreAt(), current.restoredAt(),
                    current.cancelledAt(), current.version() + 1, current.createdAt());
            return new Change(updated, Kind.DETAILS_CHANGED, Visibility.INTERNAL,
                    text(request.reason(), 10, 4000, "reason"), null, null, null);
        });
    }

    private Detail change(UUID actor, UUID id, String key, String operation, Object request, Long version,
                          Function<ChangeContext, Change> mutate) {
        String keyHash = hashKey(key);
        String fingerprint = fingerprint(operation, request);
        Incident current = store.get(id, true);
        var existing = store.receipt(actor, id, keyHash);
        if (existing.isPresent()) {
            checkReceipt(existing.get(), fingerprint);
            return detail(current, buildings.hierarchy(), clock.instant(), true);
        }
        if (require(version, "expectedVersion") != current.version()) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_VERSION_CONFLICT);
        }

        BuildingTree tree = buildings.hierarchy();
        Instant now = clock.instant();
        Change change = mutate.apply(new ChangeContext(current, tree, now));
        Incident updated = change.incident();
        List<Area> areas = change.areas();
        if (areas == null) {
            areas = store.areas(id, tree);
        } else {
            store.replaceAreas(id, areas);
        }
        store.update(updated, now);
        publish(updated, change.kind(), change.visibility(), change.message(), change.from(), change.to(), areas, tree, actor, now);
        store.saveReceipt(actor, id, keyHash, fingerprint, id, now);
        return detail(updated, tree, now, false);
    }

    private void publish(Incident i, Kind kind, Visibility visibility, String message, Status from, Status to,
                         List<Area> areas, BuildingTree tree, UUID actor, Instant now) {
        UUID updateId = UUID.randomUUID();
        var recipients = visibility == Visibility.PUBLIC
                ? audience.recipients(i.id(), tree.subtree(areas.stream().map(Area::nodeId).toList()),
                    kind.includesPreviousRecipients(), now)
                : List.<IncidentAudience.Recipient>of();
        Integer affectedResidents = visibility == Visibility.PUBLIC
                ? (int) recipients.stream().filter(IncidentAudience.Recipient::affected).count() : null;
        store.addUpdate(i, updateId, kind, visibility, message, from, to, areas, actor, now, recipients.size(), affectedResidents);
        audience.deliver(i.id(), updateId, recipients, now);
    }

    private Incident openSchedule(Incident i, Status status, Instant due, Instant estimate, String workaround, Instant now) {
        checkSchedule(due, estimate, now);
        return scheduled(i, status, due, estimate, workaround(workaround), null, null);
    }

    private Incident scheduled(Incident i, Status status, Instant due, Instant estimate, String workaround,
                               Instant restored, Instant cancelled) {
        return new Incident(i.id(), i.code(), i.type(), i.severity(), status, i.title(), workaround, i.ownerId(),
                i.detectedAt(), due, estimate, restored, cancelled, i.version() + 1, i.createdAt());
    }

    private record ChangeContext(Incident incident, BuildingTree tree, Instant now) {}
    private record Change(Incident incident, Kind kind, Visibility visibility, String message,
                          Status from, Status to, List<Area> areas) {}

    private Detail detail(Incident incident, BuildingTree tree, Instant now, boolean replayed) {
        var owner = store.owner(incident.ownerId());
        return new Detail(incident.id(), incident.code(), incident.version(), incident.type(), incident.severity(),
                incident.status(), incident.title(), incident.workaround(), store.areas(incident.id(), tree),
                owner.person(), !owner.eligible(), incident.detectedAt(), incident.createdAt(),
                incident.nextUpdateDueAt(), incident.overdue(now), incident.estimatedRestoreAt(), incident.restoredAt(),
                incident.cancelledAt(), links.count(incident.id()), store.lastRecipientCount(incident.id()),
                IncidentLifecycle.allowedActions(incident, now), replayed);
    }

    private UUID requireOwner(UUID id) {
        var candidate = store.owner(require(id, "ownerId"));
        if (candidate == null || !candidate.eligible()) {
            throw invalid("Owner must be an active Admin or Staff account");
        }
        return id;
    }

    static Set<UUID> filterScope(UUID area, BuildingTree tree) {
        if (area == null) {
            return null;
        }
        requireNode(area, tree);
        Set<UUID> scope = tree.subtree(List.of(area));
        scope.addAll(tree.lineage(area));
        return scope;
    }

    static String hashKey(String key) {
        if (key == null || key.isBlank() || key.length() > 150) {
            throw invalid("Idempotency-Key must contain 1–150 characters");
        }
        return CommandFingerprint.sha256(key);
    }

    private String fingerprint(String operation, Object body) {
        return CommandFingerprint.sha256(operation + "\n" + store.encode(body));
    }

    static UUID checkReceipt(IncidentStore.Receipt receipt, String fingerprint) {
        if (!receipt.fingerprint().equals(fingerprint)) {
            throw ExceptionFactory.business(ErrorCode.INCIDENT_IDEMPOTENCY_CONFLICT);
        }
        return receipt.incidentId();
    }
}
