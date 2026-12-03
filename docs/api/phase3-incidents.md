# Phase 3 incident API

The [incident design](../superpowers/specs/2026-12-02-phase3-incident-design.md) defines the workflow and response fields. Incidents cover electricity, water, and Wi-Fi disruptions across a building area. Individual tickets keep their own status, comments, files, and SLA.

## Operations

Admin and Staff can operate all incidents. Manager can view aggregate metrics. The owner field identifies the point of contact. Use the owner-candidates endpoint for active Admin and Staff names.

| Method and path | Request | Result |
| --- | --- | --- |
| GET /api/incidents/owner-candidates | | Array of `{id, fullName}` |
| POST /api/incidents/recipient-preview | `{areaNodeIds}` | `{areas, roomCount, recipientCount}` |
| POST /api/incidents | `type`, `severity`, `title`, `areaNodeIds`, `ownerId`, `detectedAt`, `message`, `nextUpdateDueAt`, optional `estimatedRestoreAt`, `workaround` | Incident detail with opening notice delivered |
| GET /api/incidents | Repeatable `status`, `type`, `areaNodeId`, `ownerId`, `updateOverdue`, `page`, `size` | Page of summaries with open and overdue incidents first |
| GET /api/incidents/{id} | | Incident detail with `version` and `allowedActions` |
| GET /api/incidents/{id}/updates | `page`, `size` | Newest-first page with public and internal updates |
| POST /api/incidents/{id}/updates | `expectedVersion`, `visibility`, `message`, schedule fields for public updates | Incident detail |
| POST /api/incidents/{id}/status | `expectedVersion`, `targetStatus`, `message`, schedule fields when the target is `IN_PROGRESS` | Incident detail |
| PUT /api/incidents/{id}/areas | `expectedVersion`, `areaNodeIds`, `message`, schedule fields | Incident detail |
| PATCH /api/incidents/{id} | `expectedVersion`, `reason`, any of `ownerId`, `severity`, `title` | Incident detail |
| GET /api/incidents/{id}/ticket-links | | Array of current links |
| POST /api/incidents/{id}/ticket-links | `{ticketIds}` (1–50) | Array of current links |
| POST /api/incidents/{id}/ticket-links/{ticketId}/unlink | `{reason}` | Array of current links |
| GET /api/incidents/{id}/deliveries | `updateId`, `channel`, `status`, `page`, `size` | Newest update first, then recipient name |

Area inputs accept 1–50 IDs. The server discards duplicate areas and children already covered by a selected ancestor. The preview counts configured rooms and distinct eligible residents at the time of the preview. A subsequent publication can have a different count. A publication with zero recipients succeeds. The area filter includes incidents covered by selected ancestors as well as incidents inside the selected subtree. Large lists of affected rooms and recipients use SQL Server JSON parameters to stay within the database parameter limit.

When the incident stays open, send a future `nextUpdateDueAt`. Supply the complete intended schedule with each public update. Use `null` for an unknown `estimatedRestoreAt` and an empty workaround. Either open state can be restored or cancelled. A restored incident can be reopened up to and including 24 hours after restoration. Internal notes can be added to ended incidents. `lastRecipientCount` describes the most recent public update.

Use `Idempotency-Key` (1–150 characters) for every operator write except preview. Retry the same action with the same key and body. A replay returns the latest incident detail and `replayed: true`, or the current ticket links for link commands. Include the detail response's `version` as `expectedVersion` for changes to the incident or timeline. Linking and unlinking do not require a version.

The response envelope uses `code`, an optional `message`, and `result`. Times use UTC ISO-8601, IDs are UUIDs, and page numbers begin at zero. Incident pages default to 20 and accept sizes 1–100. The inbox retains its existing pagination clamping.

| HTTP | `errorCode` | Meaning |
| --- | --- | --- |
| 400 | `ICD-001` | Malformed or invalid fields, key, or version |
| 403 | `ICD-002` | Incident access denied or someone else's notice |
| 404 | `ICD-003` | Incident, area, ticket, link, or notice missing |
| 409 | `ICD-004` | Incident version changed |
| 409 | `ICD-005` | Current state or reopen window prevents the action |
| 409 | `ICD-006` | Ticket rejected or linked elsewhere |
| 409 | `ICD-007` | Key already used for a different action or body |

Reload the permitted detail after a conflict. Wait for a successful API response before showing a publication as delivered.

## Student view and inbox

- Use `GET /api/users/me/incidents?state=ACTIVE` on the home screen and before ticket creation. Use `state=ENDED` for past incidents and omit the filter for both. `affectsMyRoom` distinguishes current room scope from linked-ticket and prior-notice access.
- Use `GET /api/users/me/incidents/{id}` for the public timeline, contact name, schedule, and the signed-in student's linked tickets. Ticket detail includes a `linkedIncident` summary or `null`. Keep the existing ticket creation and follow-up actions available.
- Use the shared `GET /api/users/me/notifications` endpoint. Entries with `type: "INCIDENT"` add `incidentId`, `incidentCode`, `status`, `kind`, and nullable `readAt` to the common `id`, `type`, `title`, `message`, and `createdAt` fields. Open the student incident detail using `incidentId`. The title and status describe the delivered update.
- Poll `GET /api/users/me/notifications/unread-count` on page load, on window focus, and every 60 seconds. It returns `{count}` for unread incident notices. The inbox list's `unreadOnly=true` filters to the same set.
- Use `POST /api/users/me/notifications/{noticeId}/read` with no body for an incident entry. It returns the entry with its first `readAt`. Pass back the opaque `id` from the inbox as received.

The student inbox keeps its existing User-role requirement. General notices remain visible and deduplicated by dispatch. Read tracking applies to incident entries. The shared inbox and its read routes replace the draft paths under `/incident-notices` in the design.

Publications are delivered to active User-role residents based on the current assignment window and to active linked-ticket reporters with that role. Restoration, cancellation, reopening, and scope changes also reach eligible prior recipients. Manager accounts are excluded from incident delivery. The delivery log records `SENT` when the notice is in the account's inbox and leaves read state private.

## Metrics

`GET /api/incidents/metrics?from=…&to=…` supports optional `type` and `areaNodeId`. Use UTC times for the inclusive start and exclusive end of the creation cohort. Admin, Staff, and Manager can access the aggregate.

- `incidentCount`, `cancelledCount`, and `asOf` describe the cohort.
- `firstNotice`, `firstTicketToNotice`, and `restore` each return `{medianSeconds, sampleCount}`. The median is `null` for an empty sample. The first-ticket metric considers current links to tickets created before the opening notice.
- `updatePromises` returns `{met, missed, rate}`. The rate ranges from 0 to 1 and is `null` with zero counted promises.
- `notifiedResidentCount` counts distinct recipient accounts. `notices` groups notices by `channel` and `status`.

`GET /api/incidents/metrics/records` uses the same filters and accepts `metric=FIRST_NOTICE|FIRST_TICKET_TO_NOTICE|UPDATE_PROMISES|RESTORE`, `page`, and `size`. Admin and Staff can inspect individual records with `startAt`, `endAt`, `dueAt`, `seconds`, `included`, and `reason`. Cancelled incidents appear as excluded records. The aggregate excludes them from all measures except the cohort and cancellation counts.

## Acceptance and rollout

- Publish the operator and student screens against the documented APIs. Check preview, a public progress update, an internal note, the unread count, and the ticket link.
- Have a student in room A301 report a water issue. Link the ticket to a floor 3 incident. Check that scope notifications reach floor 3 and that another floor's accounts cannot open it without a qualifying link or notice.
- Restore the incident, retry the same command, and confirm the student's individual ticket still accepts a comment and that ticket creation remains available.
- Verify the backend with the Java 21 test suite on a temporary SQL Server 2022 database with Redis 7.2 and Kafka 3.8.1. The live HTTP test runs the defense scenario with bearer authentication and measures publication to 2,000 recipients using temporary accounts. The operator and student UI acceptance (T26) requires the separate frontend.

In-app delivery is synchronous and transactional. Email and WebSocket invalidation are optional design items and remain outside this delivery. Overdue flags are evaluated on reads, so this feature needs no scheduled job.
