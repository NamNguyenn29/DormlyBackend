package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.dto.response.InboxNotificationResponseDto;
import com.example.DormlyBackend.service.notification.MyNotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** A student's own notices. The recipient is always the session's account. */
@PreAuthorize("hasRole('USER') and @incidentAccessPolicy.active(principal)")
@RestController
@RequestMapping("/api/users/me/notifications")
@RequiredArgsConstructor
public class MyNotificationController {

    private final MyNotificationService myNotificationService;

    /**
     * @param page 0-based page number
     * @param size page size, clamped to 1..100
     */
    @GetMapping
    public ApiResponse<Page<InboxNotificationResponseDto>> list(
            @AuthenticationPrincipal UserPrincipal principal,
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.<Page<InboxNotificationResponseDto>>builder()
                .message("Notifications fetched successfully")
                .result(myNotificationService.list(principal.getId(), unreadOnly, page, size))
                .build();
    }

    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> unreadCount(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.<UnreadCount>builder().result(new UnreadCount(myNotificationService.unreadCount(principal.getId())))
                .build();
    }

    @PostMapping("/{noticeId}/read")
    public ApiResponse<InboxNotificationResponseDto> markRead(
            @AuthenticationPrincipal UserPrincipal principal, @PathVariable String noticeId) {
        return ApiResponse.<InboxNotificationResponseDto>builder()
                .result(myNotificationService.markRead(principal.getId(), noticeId)).build();
    }

    public record UnreadCount(long count) {}
}
