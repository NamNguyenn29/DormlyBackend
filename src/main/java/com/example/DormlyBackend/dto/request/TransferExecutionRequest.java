package com.example.DormlyBackend.dto.request;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** Body of the transfer execution call; the whole body is optional. */
@Data
@NoArgsConstructor
public class TransferExecutionRequest {

    /** Room to move into instead of the stored one; null keeps the stored one. */
    private UUID toRoomId;
}
