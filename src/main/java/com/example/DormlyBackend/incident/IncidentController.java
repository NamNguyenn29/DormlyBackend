package com.example.DormlyBackend.incident;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.dto.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

import static com.example.DormlyBackend.incident.IncidentApi.*;

@RestController
@RequestMapping("/api/incidents")
@RequiredArgsConstructor
@PreAuthorize(IncidentAccessPolicy.OPERATORS)
class IncidentController {
    private final IncidentService incidents;
    private final IncidentLinks links;
    private final IncidentNotices notices;

    @PostMapping
    public ApiResponse<Detail> create(@AuthenticationPrincipal UserPrincipal principal,
                                      @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                      @RequestBody Open request) {
        return response(incidents.create(principal.getId(), key, request));
    }

    @GetMapping
    public ApiResponse<Page<Summary>> list(@RequestParam(required = false) List<Status> status,
                                           @RequestParam(required = false) Type type,
                                           @RequestParam(required = false) UUID areaNodeId,
                                           @RequestParam(required = false) UUID ownerId,
                                           @RequestParam(required = false) Boolean updateOverdue,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return response(incidents.list(status, type, areaNodeId, ownerId, updateOverdue, IncidentInput.page(page, size)));
    }

    @GetMapping("/owner-candidates")
    public ApiResponse<List<Person>> owners() {
        return response(incidents.ownerCandidates());
    }

    @GetMapping("/{id}")
    public ApiResponse<Detail> get(@PathVariable UUID id) {
        return response(incidents.get(id));
    }

    @GetMapping("/{id}/updates")
    public ApiResponse<Page<Update>> timeline(@PathVariable UUID id,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "20") int size) {
        return response(incidents.timeline(id, IncidentInput.page(page, size)));
    }

    @PostMapping("/{id}/updates")
    public ApiResponse<Detail> postUpdate(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
                                          @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                          @RequestBody PostUpdate request) {
        return response(incidents.postUpdate(principal.getId(), id, key, request));
    }

    @PostMapping("/{id}/status")
    public ApiResponse<Detail> changeStatus(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
                                            @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                            @RequestBody ChangeStatus request) {
        return response(incidents.changeStatus(principal.getId(), id, key, request));
    }

    @PutMapping("/{id}/areas")
    public ApiResponse<Detail> changeAreas(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
                                           @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                           @RequestBody ChangeAreas request) {
        return response(incidents.changeAreas(principal.getId(), id, key, request));
    }

    @PatchMapping("/{id}")
    public ApiResponse<Detail> editDetails(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
                                            @RequestHeader(name = "Idempotency-Key", required = false) String key,
                                            @RequestBody EditDetails request) {
        return response(incidents.editDetails(principal.getId(), id, key, request));
    }

    @PostMapping("/recipient-preview")
    public ApiResponse<Preview> preview(@RequestBody PreviewRequest request) {
        return response(incidents.preview(request));
    }

    @GetMapping("/{id}/ticket-links")
    public ApiResponse<List<IncidentLinks.Link>> links(@PathVariable UUID id) {
        return response(links.list(id));
    }

    @PostMapping("/{id}/ticket-links")
    public ApiResponse<List<IncidentLinks.Link>> link(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
            @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody IncidentLinks.LinkRequest request) {
        return response(links.link(principal.getId(), id, key, request));
    }

    @PostMapping("/{id}/ticket-links/{ticketId}/unlink")
    public ApiResponse<List<IncidentLinks.Link>> unlink(@AuthenticationPrincipal UserPrincipal principal, @PathVariable UUID id,
            @PathVariable UUID ticketId, @RequestHeader(name = "Idempotency-Key", required = false) String key,
            @RequestBody IncidentLinks.UnlinkRequest request) {
        return response(links.unlink(principal.getId(), id, ticketId, key, request));
    }

    @GetMapping("/{id}/deliveries")
    public ApiResponse<Page<Delivery>> deliveries(@PathVariable UUID id, @RequestParam(required = false) UUID updateId,
            @RequestParam(required = false) DeliveryChannel channel, @RequestParam(required = false) DeliveryStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return response(notices.deliveries(id, updateId, channel, status, IncidentInput.page(page, size)));
    }

    static <T> ApiResponse<T> response(T result) {
        return ApiResponse.<T>builder().result(result).build();
    }
}
