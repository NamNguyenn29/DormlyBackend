package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import com.example.DormlyBackend.exception.model.BusinessException;
import com.example.DormlyBackend.service.BuildingTree;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.Area;

final class IncidentInput {
    private IncidentInput() {}

    static BusinessException invalid(String message) {
        return ExceptionFactory.business(ErrorCode.INCIDENT_INVALID, message);
    }

    static <T> T require(T value, String field) {
        if (value == null) {
            throw invalid(field + " is required");
        }
        return value;
    }

    static String text(String value, int min, int max, String field) {
        String trimmed = require(value, field).strip();
        if (trimmed.length() < min || trimmed.length() > max) {
            throw invalid(field + " must be " + min + "–" + max + " characters");
        }
        return trimmed;
    }

    static String workaround(String value) {
        return value == null ? null : text(value, 0, 2000, "workaround");
    }

    static void checkSchedule(Instant due, Instant estimate, Instant now) {
        if (!require(due, "nextUpdateDueAt").isAfter(now)) {
            throw invalid("nextUpdateDueAt must be in the future");
        }
        if (estimate != null && !estimate.isAfter(now)) {
            throw invalid("estimatedRestoreAt must be in the future");
        }
    }

    static PageRequest page(int page, int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw invalid("page must be at least 0 and size must be between 1 and 100");
        }
        return PageRequest.of(page, size);
    }

    static List<UUID> ids(List<UUID> ids, String field) {
        if (ids == null || ids.isEmpty() || ids.size() > 50 || ids.stream().anyMatch(Objects::isNull)) {
            throw invalid(field + " must contain 1–50 IDs");
        }
        return ids.stream().distinct().sorted().toList();
    }

    static List<Area> normalizeAreas(List<UUID> ids, BuildingTree tree) {
        var selected = new HashSet<>(ids(ids, "areaNodeIds"));
        selected.forEach(id -> requireNode(id, tree));
        List<Area> normalized = selected.stream()
                .filter(id -> tree.lineage(id).stream().skip(1).noneMatch(selected::contains))
                .map(id -> area(id, tree))
                .sorted(Comparator.comparing(Area::name).thenComparing(Area::nodeId))
                .toList();
        if (normalized.isEmpty()) {
            throw invalid("The selected building nodes have no distinct root");
        }
        return normalized;
    }

    static Area area(UUID id, BuildingTree tree) {
        return new Area(id, tree.name(id), tree.path(id));
    }

    static void requireNode(UUID id, BuildingTree tree) {
        if (!tree.contains(id)) {
            throw ExceptionFactory.notFound(ErrorCode.INCIDENT_NOT_FOUND, "Building node");
        }
    }
}
