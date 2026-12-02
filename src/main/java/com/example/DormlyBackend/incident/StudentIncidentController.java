package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.dto.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;
import static com.example.DormlyBackend.incident.IncidentController.response;

@RestController
@RequestMapping("/api/users/me/incidents")
@RequiredArgsConstructor
@PreAuthorize(IncidentAccessPolicy.SELF)
class StudentIncidentController {
    private final StudentIncidents incidents;

    @GetMapping
    public ApiResponse<Page<MySummary>> list(@AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(required = false) StudentState state, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return response(incidents.list(principal.getId(), state, IncidentInput.page(page, size)));
    }

    @GetMapping("/{id}")
    public ApiResponse<MyDetail> get(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id) {
        return response(incidents.get(principal.getId(), id));
    }
}
