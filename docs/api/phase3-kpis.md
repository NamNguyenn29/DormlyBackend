# Phase 3 operational KPIs

The ticket and incident endpoints return `ApiResponse.result`. Active Admin, Staff and Manager accounts can read aggregates. Active Admin and Staff can read metric records. Staff and Admin have the same operational area visibility as their ticket and incident lists. Managers receive aggregate values only. Student ticket, incident and inbox routes keep their own ownership and audience rules.

Send the same filters and the summary's returned `asOf` to paginate records and reproduce a calculation. `page` starts at zero and `size` accepts 1–100. Rows include the underlying ID, an inclusion flag, and available inputs or an exclusion reason. Ticket rows use `ticketId` and, where applicable, a `cycleId` or logical `closureId`. Incident rows use `incidentId` and, where applicable, an `updateId`. The operator ticket/incident detail endpoints can be opened from those IDs.

Dates are ISO 8601 instants. The cohort starts at `from` inclusive and ends at `to` exclusive. `asOf` defaults to the server clock and cannot be in the future. Events at the cutoff count. Events after it do not. Convert date pickers in Asia/Ho_Chi_Minh to instants using local midnight through the midnight after the last selected day. Rates range from 0 to 1 and should be displayed with their numerator and denominator. Display `null` as “Chưa đủ dữ liệu.” A measured zero is a real zero.

## Tickets

- Aggregate `GET /api/tickets/metrics`
- Records `GET /api/tickets/metrics/records?metric=…`

Both routes accept optional `from`, `to`, `asOf`, `category`, `priority`, `buildingNodeId`, `assigneeId`, `unassigned` and `cohort`. `buildingNodeId` includes descendants. An unmatched ID returns an empty cohort. `unassigned=true` is exclusive with `assigneeId` and means there are no assignee links. `cohort=LIVE` is the default and includes existing non-demo tickets. `cohort=DEMO` selects explicitly tagged fixtures. Category, priority, area hierarchy and assignee filters reflect the current data. The cutoff bounds events and observations, so it cannot recover an old area hierarchy or assignment.

| Aggregate | Records metric | Cohort and reconciliation |
| --- | --- | --- |
| `firstResponse` | `FIRST_RESPONSE` | Ticket creation. Median elapsed minutes to the stored first public staff/admin reply or public resolution. Student replies, internal comments, assignment and automated notices do not start a sample. Count included rows and take the median of `calculatedValue`. |
| `firstResolution`, `latestResolution` | `FIRST_RESOLUTION`, `LATEST_RESOLUTION` | Ticket creation. The earliest and latest recorded Phase 3 resolution reached by the cutoff. A new cycle preserves the prior resolution, so the latest achieved resolution can be shown while rework is in progress. Count included rows and take the median of elapsed minutes. |
| `responseSla` | `RESPONSE_SLA` | Ticket creation. Eligible and breached counts use one response obligation per ticket. |
| `resolutionSla` | `RESOLUTION_SLA` | Cycle opening. Eligible and breached counts use one obligation per processing cycle. Each prior or reopened cycle retains its own baseline and outcome. |
| `ticketSla` | `TICKET_SLA` | Ticket creation. Count each ticket once if it has an eligible response or in-range cycle obligation. A ticket breaches if any eligible obligation breaches. Sum `obligationCount` and `breachedObligationCount` in the detail for the obligation totals. |
| `rework` | `REWORK` | Ticket creation. The first resolution needs a full 72-hour observation window. Count requests made in that first window and count each ticket once in the rate. |
| `closedReopen` | `CLOSED_REOPEN` | Closure time. An observed transition from resolved to closed needs a full 168-hour observation window. A valid request falls within that closure's window. Its decision counts if recorded by the cutoff. Group included records by `ticketId`. `reopenRate` uses `requestedTicketCount / eligibleTicketCount`, and `approvedReopenRate` uses `approvedTicketCount / eligibleTicketCount`. The existing closure-level counters still describe individual closures and requests. |
| `closure` | `CLOSURE` | Closure time. Each actual closure can appear after a separate processing cycle. Sum `closeReason` modes for student confirmation, automatic closure, admin closure, and historical unknown. `closeNote` carries the recorded admin reason when available. |
| `backlog` | `BACKLOG` | Ticket creation. Included rows have status `OPEN` or `IN_PROGRESS` at the cutoff. Age in minutes runs from creation to cutoff. The buckets are [0,1), [1,3), [3,7), and [7,∞) elapsed days. Group included rows by priority, recorded node ID and assignee ID. `id: null` means no recorded area or no assignee, depending on the grouping. Each assignee gets one count for a shared ticket. Open totals count a shared ticket once. |

SLA uses the original stored baseline deadline. The shipped v1 policy runs 24/7 in elapsed hours, including weekends. Low priority allows 24 hours for a response and 120 for resolution. Medium allows 8 and 72 hours. High and urgent allow 1 and 24 hours. Approved operational deadline changes affect the live ticket's current deadline. Reports continue to measure the baseline. A deadline becomes eligible when it reaches the cutoff, even if work finished earlier. Before that point it is excluded. An incomplete obligation becomes overdue strictly after the deadline. Completion by the deadline is on time. Rejection by the deadline excludes an unfinished obligation. Rejection after the deadline is a breach.

Phase 3 uses the recorded creation event when present. Historical conversions use the original audit creation timestamp when known. Audit timestamps use the application server's local timezone convention. Phase 3 event timestamps are absolute instants. Legacy tickets can contribute to backlog, and only recorded timing evidence contributes to durations. A missing baseline is excluded. An imported closure marker is not counted as an observed closure. For a historical backlog, use the recorded status transition or a current status whose last audit timestamp is at or before the cutoff. If neither is available, the row has `STATUS_NOT_KNOWN_AT_CUTOFF`. Missing historical states, durations and closure modes are never reconstructed from the current row by treating it as a historical event.

## Incidents

- Aggregate `GET /api/incidents/metrics?from=…&to=…`
- Records `GET /api/incidents/metrics/records?metric=…&from=…&to=…`

Both require the incident creation window and accept `asOf`, `type` and `areaNodeId`. The area filter matches the current incident scope using the same ancestor/descendant overlap as the operator list. For example, filtering by a room includes an incident scoped to its floor. Metrics exclude incidents that are cancelled at cutoff. They still appear in the cohort count and their records show `CANCELLED`.

- `firstNotice` (`FIRST_NOTICE`) measures detection to the first public publication. `createdToFirstNotice` (`CREATED_TO_FIRST_NOTICE`) starts at the stored incident creation time. The current workflow publishes the opening in the same transaction and timestamp as creation, so 0 seconds is expected there.
- `firstTicketToNotice` (`FIRST_TICKET_TO_NOTICE`) uses the earliest ticket created before the notice among links effective at cutoff. `restore` (`RESTORE`) runs from detection to recorded restoration. Duration metrics return `medianSeconds` and `sampleCount`.
- `updatePromises` (`UPDATE_PROMISES`) measures a public update's promised deadline against the next public update. A next update at or before the deadline is `MET`. A later one is `LATE_UPDATE`. A promise with no next update is `OVERDUE` strictly after its deadline and `PENDING` until then. Internal notes do not satisfy a promise. The denominator `eligibleCount` is `met + missed`.
- `affectedResidentCount` sums the first notice's stored affected-resident count for each measured, uncancelled incident. It counts incident–resident pairs. A resident affected by two incidents contributes to both. `affectedResidentSampleCount` counts incidents with a stored snapshot. `FIRST_NOTICE` records expose the individual counts for reconciliation. The snapshot uses current active student room assignments in the publication's area. Linked-ticket reporters outside the area and prior recipients are not counted as affected by that publication. Publications before the snapshot migration have an unknown count. The aggregate sum is `null` if all counts are unknown.
- `notifiedResidentCount` remains the number of distinct recipient accounts with inbox notices. `readResidentCount` counts distinct accounts whose incident notice was marked read by cutoff. `notices` preserves delivery counts by status and channel. Use the separately labeled affected, notified and marked-read values on the UI.

## Legacy dashboard adapters

`GET /api/analytics/overview` and `GET /api/analytics/operations` keep their response fields and existing card labels. Ticket card `change` and `trend` fields are nullable. Overview resolution time keeps its localized string when sampled and returns `null` otherwise. Operations `resolutionTrends[].days` contains the mean elapsed days to the first known resolution for that resolution month, or `null`. Category and complaint lists use persisted tickets. Complaint breakdown uses the stored `ROOMMATE` category, and the transfer card counts pending transfer requests. Demo-tagged tickets are reported through `cohort=DEMO` on the dedicated endpoint. Use the dedicated routes for date-filtered duration, SLA, reopen, closure and backlog panels.

The [capstone fixture](../demo/phase3-kpi.md) includes fixed timestamps, example filters, and an HTTP reconciliation script.
