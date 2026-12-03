# Ticket Phase 3 Cutover Runbook

The current ticket flow (`TICKET_PHASE3_MODE=ACTIVE`) is the default. This runbook covers
databases that already hold tickets created before it, including a freshly created database,
which is seeded with one such sample ticket.

## 1. What happens to unconverted tickets

Until a ticket has been converted:

- It can be viewed, commented on, assigned, claimed, started and rejected.
- Resolving, confirming, requesting rework, withdrawing a resolution and admin closing are refused
  with HTTP `409` (`TKT-020`).
- It is not checked for overdue deadlines or auto-closed.

The application logs `N ticket(s) await conversion` at startup while any remain.

Conversion only adds data (a handling cycle, or a closure marker for closed and rejected tickets).
It deletes no ticket, comment, attachment or history entry. Running it again converts only what is
still unconverted.

## 2. Modes

| `TICKET_PHASE3_MODE` | Behavior |
|---|---|
| `ACTIVE` (default, also when blank) | Current ticket flow. |
| `READ_ONLY` | Ticket changes are refused; reads work. Used by the conversion process. |
| `LEGACY` | Old flow. New tickets cannot be resolved until converted. Refused at startup once a conversion has completed. |

Any other value stops startup.

## 3. Operator commands

The application runs one maintenance action and exits when started with
`--ticket.phase3.maintenance=<action>`:

| Action | Effect | Required mode |
|---|---|---|
| `preflight` | Reports unconverted tickets, warnings and blockers. Changes no ticket. | any |
| `convert` | Runs preflight, converts every unconverted ticket, verifies the result. | `READ_ONLY` |

Exit code `0` means success, `1` means blockers were found or the conversion failed, `2` means the
action is unknown or not allowed in the current mode. Lines start with `[TICKET-MAINTENANCE]`.

Always run these processes with `TICKET_PHASE3_MODE=READ_ONLY` so their scheduled jobs write nothing.

With Docker Compose:

```bash
docker compose run --rm -e TICKET_PHASE3_MODE=READ_ONLY backend \
  --ticket.phase3.maintenance=preflight --spring.kafka.listener.auto-startup=false
```

With a built jar (set the same database, Redis, Kafka and signing variables as the server):

```bash
TICKET_PHASE3_MODE=READ_ONLY java -jar target/DormlyBackend-*.jar \
  --ticket.phase3.maintenance=preflight --server.port=0 --spring.kafka.listener.auto-startup=false
```

Replace `preflight` with `convert` to convert.

## 4. Procedure

1. **Deploy** this version. With the application running, run `preflight`.
2. **Fix blockers.** A ticket that is `IN_PROGRESS` or `RESOLVED` needs at least one active staff or
   admin assignee other than its reporter. Assign one as an admin while the application is running:
   `PUT /api/tickets/{ticketId}/assignees` with an `Idempotency-Key` header and body
   `{"expectedVersion": <version>, "userIds": ["<userId>"], "reason": "<at least 10 characters>"}`.
   Do not change ticket statuses to get past the check. Warnings do not block: a closed ticket
   without a closing time is converted, but cannot be reopened.
3. **Stop the application** so nothing writes during the conversion (`docker compose stop backend`).
4. **Back up the database**, for example:
   ```bash
   sqlcmd -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -Q "BACKUP DATABASE [dormly] TO DISK = N'/var/opt/mssql/backup/dormly_pre_phase3.bak' WITH CHECKSUM"
   ```
5. **Run `convert`** and check that it exits with `0`.
6. **Run `preflight`** again; it must report `0 unconverted ticket(s)`.
7. **Start the application** (`docker compose up -d backend`).

Converted tickets that were `RESOLVED` get a new confirmation window starting at the conversion.
The application reminds the reporter after 48 hours and closes the ticket after 72 hours.

## 5. Monitoring notifications

Ticket notifications are queued in `ticket_outbox_events`, with one row per recipient and channel in
`ticket_deliveries`. An event stays in `RETRY_SCHEDULED` while any recipient is unserved and is
retried for those recipients only, after 1, 5, 15, 60 and 240 minutes. After the last retry the
event and its unsent deliveries become `FAILED`; fix the channel configuration before requeueing.

## 6. If something goes wrong

1. Do not delete conversion records, cycles or history events.
2. Set `TICKET_PHASE3_MODE=READ_ONLY` and restart: ticket changes stop and data is preserved.
3. Investigate with `ticket_history_events`, `ticket_processing_cycles` and
   `ticket_phase3_activations`. A failed `convert` can be run again once the cause is fixed.
4. Restore the backup only as a last resort; it discards everything written after it was taken.
