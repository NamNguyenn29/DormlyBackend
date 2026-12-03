package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.dto.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentController.response;

@RestController
@RequestMapping("/api/incidents/metrics")
@RequiredArgsConstructor
class IncidentMetricsController {
    private final IncidentMetrics metrics;

    @GetMapping
    @PreAuthorize(IncidentAccessPolicy.REPORTERS)
    public ApiResponse<IncidentMetrics.Metrics> aggregate(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf,
            @RequestParam(required = false) IncidentApi.Type type,
            @RequestParam(required = false) UUID areaNodeId) {
        return response(metrics.summary(from, to, asOf, type, areaNodeId));
    }

    @GetMapping("/records")
    @PreAuthorize(IncidentAccessPolicy.OPERATORS)
    public ApiResponse<Page<IncidentMetrics.MetricRecord>> records(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant asOf,
            @RequestParam(required = false) IncidentApi.Type type,
            @RequestParam(required = false) UUID areaNodeId,
            @RequestParam(required = false) IncidentMetrics.Metric metric,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return response(metrics.records(from, to, asOf, type, areaNodeId,
                IncidentInput.require(metric, "metric"), IncidentInput.page(page, size)));
    }
}
