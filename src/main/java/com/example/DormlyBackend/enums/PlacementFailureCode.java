package com.example.DormlyBackend.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Why a student cannot be placed in a room, or why an approved transfer could not be carried out.
 *
 * <p>The constant name is the stable, machine-readable code that clients receive; {@code field} and
 * {@code message} are what a direct assignment request reports in its field error, and the message is
 * also stored as the failure reason of a transfer.
 */
@Getter
@RequiredArgsConstructor
public enum PlacementFailureCode {

    ROOM_NOT_CONFIGURED("maxCapacity", "Phòng chưa được cấu hình sức chứa"),
    ROOM_UNAVAILABLE("status", "Phòng đang không nhận sinh viên"),
    ROOM_FULL("currentOccupancy", "Phòng không còn chỗ trong khoảng thời gian yêu cầu"),
    GENDER_NOT_ALLOWED("gender", "Giới tính của sinh viên không phù hợp với phòng"),
    GENDER_UNVERIFIABLE("gender", "Chưa xác minh được giới tính của sinh viên hoặc người đang ở phòng"),
    STUDENT_ALREADY_ASSIGNED("userId", "Sinh viên đã được xếp phòng trong khoảng thời gian này"),
    INVALID_PERIOD("endDate", "Ngày kết thúc phải sau ngày bắt đầu"),
    NO_ELIGIBLE_ROOM("room", "Không có phòng phù hợp để xếp tự động"),
    SAME_ROOM("toRoomId", "Phòng đích trùng với phòng hiện tại"),
    STUDENT_NOT_IN_SOURCE_ROOM("userId", "Sinh viên không còn ở phòng trong đơn chuyển"),
    ALLOCATION_BUSY("room", "Hệ thống xếp phòng đang bận, hãy thử lại"),
    UNEXPECTED_ERROR("room", "Lỗi không xác định khi chuyển phòng, hãy thử lại");

    private final String field;
    private final String message;
}
