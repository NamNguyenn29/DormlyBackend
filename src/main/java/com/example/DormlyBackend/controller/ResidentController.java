package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.dto.response.ResidentResponseDto;
import com.example.DormlyBackend.service.ResidentDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Read-only resident directory for operating screens. */
@PreAuthorize("hasAnyRole('ADMIN','STAFF')")
@RestController
@RequestMapping("/api/residents")
@RequiredArgsConstructor
public class ResidentController {

    private final ResidentDirectoryService residentDirectoryService;

    /** @return every resident, ordered by name */
    @GetMapping
    public ApiResponse<List<ResidentResponseDto>> list() {
        return ApiResponse.<List<ResidentResponseDto>>builder()
                .message("Residents fetched successfully")
                .result(residentDirectoryService.list())
                .build();
    }
}
