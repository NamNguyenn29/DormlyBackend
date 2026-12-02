# Room assignment and room transfer

Approving a transfer no longer means the student has moved. The decision (`status`) and the move
(`executionStatus`) are separate, and the mandatory room conditions are never relaxed.

## Changes the frontend must handle

1. **Show `executionStatus`, not only `status`.** `APPROVED` + `WAITING` or `FAILED` means the student
   is still in the old room.
2. **A transfer can be approved with HTTP 200 and still not move anyone.** Read
   `result.executionStatus` and `result.failureCode`.
3. **New action "execute / retry"** for staff: `POST /api/transfer-request/{id}/execute`.
4. **Decided requests are final.** A second `PATCH .../status` and `DELETE` of a decided request now
   answer `409`.
5. **Refusals on assignment endpoints carry a code** in `result[0].rejectedValue`.
6. **`currentOccupancy` sent to building node create/update is ignored.** It is derived from
   assignments.
7. **Students need a recorded gender** to enter a room with a gender policy, or an occupied room
   without one.

## Transfer requests

| Field in responses | Values |
|---|---|
| `status` | `PENDING`, `APPROVED`, `REJECTED` (unchanged) |
| `executionStatus` | `WAITING`, `MOVED`, `FAILED`; `null` while pending, when rejected, and for requests approved before this change |
| `toRoomId` | room chosen by staff, or `null` |
| `failureCode` | one of the codes below when `FAILED`, else `null` |
| `failureReason` | message for the code, ready to show |
| `executedAt` | last attempt |
| `resultingAssignmentId` | the student's assignment after `MOVED` |

### `PATCH /api/transfer-request/{id}/status` (ADMIN, STAFF)

```json
{ "status": "APPROVED", "toRoomId": "<room id, optional>", "reviewNote": "optional" }
```

- `status` must be `APPROVED` or `REJECTED` (`400` otherwise).
- With `toRoomId` the move is attempted at once; the result is `MOVED` or `FAILED`.
- Without it the result is `WAITING`; execute later.
- Unknown room: `404`, the request stays `PENDING`. Already decided: `409`.

### `POST /api/transfer-request/{id}/execute` (ADMIN, STAFF)

Body optional: `{ "toRoomId": "..." }` replaces the stored target.

- Allowed for `APPROVED` requests that are `WAITING`, `FAILED` or have no execution status.
- Safe to repeat: after `MOVED` it returns the same result and creates nothing.
- `409` when not approved, or already moved and a different `toRoomId` is given.
- `400` when there is no stored target and none is given.

The move ends the stay in the source room and starts one in the target room at the same moment,
keeping the previous end date. The student must still be in the source room.

## Failure codes

| Code | Meaning |
|---|---|
| `ROOM_FULL` | no free bed during the requested period |
| `GENDER_NOT_ALLOWED` | room policy or current roommates do not match |
| `GENDER_UNVERIFIABLE` | the student's or a roommate's gender is not recorded |
| `ROOM_UNAVAILABLE` | room status is not one of `ENABLE`, `AVAILABLE`, `ACTIVE`, `VACANT`, `OPEN` (or empty) |
| `ROOM_NOT_CONFIGURED` | room has no positive `maxCapacity` |
| `SAME_ROOM` | target equals the source room (transfer) |
| `STUDENT_NOT_IN_SOURCE_ROOM` | the student has since moved elsewhere or moved out (transfer) |
| `ALLOCATION_BUSY` | another allocation held the lock too long; retry |
| `UNEXPECTED_ERROR` | see the server log; retry |
| `STUDENT_ALREADY_ASSIGNED` | direct create or extension would overlap another stay |
| `INVALID_PERIOD` | end date is not after start date |
| `NO_ELIGIBLE_ROOM` | automatic assignment; the message counts rooms per failed condition |

## Room assignment endpoints

A refusal is `400` with the usual validation shape:

```json
{
  "code": 400,
  "message": "Invalid request",
  "result": [{ "field": "currentOccupancy", "message": "...", "rejectedValue": "ROOM_FULL" }]
}
```

- `POST /api/room-assignments` refuses a student who already has a stay in that period; use
  `assign-manual` to move someone.
- `assign-manual` and `assign-auto` end the previous stay and release the old room.
- `assign-manual` now also refuses closed rooms and mixed-gender rooms.
- `assign-auto` considers only leaf rooms with a capacity (never floors) and gives up only
  preferences (friend, habits).
- `PUT /{id}`: shortening is always allowed; extending is checked like a new stay.
- A booking replaced or cancelled before it starts is kept with `startDate == endDate` (the moment of
  cancellation) and a note.

When the allocation lock is unavailable for 15 seconds, these endpoints answer `409`
("Room allocation is busy, please retry").
