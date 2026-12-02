package com.example.DormlyBackend.controller;

import com.example.DormlyBackend.configuration.security.UserPrincipal;
import com.example.DormlyBackend.dto.request.ChangePasswordRequest;
import com.example.DormlyBackend.dto.request.UserRequest;
import com.example.DormlyBackend.dto.response.ApiResponse;
import com.example.DormlyBackend.dto.response.MyProfileResponseDto;
import com.example.DormlyBackend.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/users/me")
@PreAuthorize("hasRole('MANAGER')")
@RequiredArgsConstructor
public class ManagerProfileController {

    private final UserService userService;

    @GetMapping("/profile")
    public ApiResponse<MyProfileResponseDto> getProfile(@AuthenticationPrincipal UserPrincipal principal) {
        return ApiResponse.<MyProfileResponseDto>builder()
                .result(new MyProfileResponseDto(userService.getById(principal.getId())))
                .message("Profile fetched successfully")
                .build();
    }

    @PutMapping("/profile")
    public ApiResponse<MyProfileResponseDto> updateProfile(@AuthenticationPrincipal UserPrincipal principal,
                                                          @RequestBody @Valid UserRequest request) {
        return ApiResponse.<MyProfileResponseDto>builder()
                .result(new MyProfileResponseDto(userService.update(principal.getId(), request)))
                .message("Profile updated successfully")
                .build();
    }

    @PutMapping("/update-password")
    public ApiResponse<Void> updatePassword(@AuthenticationPrincipal UserPrincipal principal,
                                            @RequestBody @Valid ChangePasswordRequest request) {
        userService.updatePassword(principal.getId(), request);
        return ApiResponse.<Void>builder().message("Update password successfully").build();
    }
}
