package com.example.DormlyBackend.service;

import com.example.DormlyBackend.exception.code.ErrorCode;
import com.example.DormlyBackend.exception.factory.ExceptionFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.CallableStatement;
import java.sql.Types;

/**
 * Serialises every change to who lives where, across threads and application instances.
 *
 * <p>One database-wide application lock (SQL Server {@code sp_getapplock}) is used instead of row
 * locks per room and student: a move touches several rooms, automatic assignment chooses its room
 * only after reading all of them, and assignment volume in a dormitory is small. The lock belongs to
 * the surrounding transaction and is released when it commits or rolls back.
 */
@Component
@RequiredArgsConstructor
public class RoomOccupancyLock {

    // A callable statement reads the return code without changing session settings of the pooled
    // connection. Parameters: resource, mode, owner, timeout in milliseconds.
    private static final String ACQUIRE = "{? = call sp_getapplock(?, 'Exclusive', 'Transaction', ?)}";
    // With autocommit off, SQL Server opens the transaction only at the first statement that reads a
    // table; a procedure call alone does not, and a transaction-owned lock cannot be taken without
    // one. node_types is read because it is practically never written.
    private static final String OPEN_TRANSACTION = "SELECT TOP (1) 1 FROM node_types";
    private static final String RESOURCE = "dormly.room-occupancy";
    private static final int TIMEOUT_MILLIS = 15_000;

    private final JdbcTemplate jdbcTemplate;

    /**
     * Waits for the lock. Call it before reading the assignments or rooms the change depends on.
     * Re-entrant within one transaction.
     *
     * @throws com.example.DormlyBackend.exception.model.BusinessException {@code ROOM_ALLOCATION_BUSY}
     *         when the lock is not granted within 15 seconds
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void acquire() {
        jdbcTemplate.queryForList(OPEN_TRANSACTION, Integer.class);
        Integer outcome = jdbcTemplate.execute((ConnectionCallback<Integer>) connection -> {
            try (CallableStatement call = connection.prepareCall(ACQUIRE)) {
                call.registerOutParameter(1, Types.INTEGER);
                call.setString(2, RESOURCE);
                call.setInt(3, TIMEOUT_MILLIS);
                call.execute();
                return call.getInt(1);
            }
        });
        if (outcome == null || outcome < 0) {
            throw ExceptionFactory.business(ErrorCode.ROOM_ALLOCATION_BUSY);
        }
    }
}
