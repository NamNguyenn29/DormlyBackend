# Resident directory and self-service APIs

Frontend contracts for the resident directory, student notifications and roommates, and Manager
profile and password.

## Common rules

- Send the access token as `Authorization: Bearer <token>`.
- Success bodies are wrapped: `{ "code": 200, "message": "…", "result": … }`.
- No token: `401`. Signed in with a role that is not listed: `403`. Show an error for both; never
  replace missing data with sample or default values.
- "My" endpoints identify the account through the access token. Omit user, recipient and room
  identifiers from the request.
- The student role is `User`.

## Resident directory

`GET /api/residents` — **Admin, Staff**

Use it instead of `GET /api/users` (now Admin only) wherever a screen needs to show or pick a
resident: students, assignments, documents, rooms, transfers, invoices, notification recipients and
the dashboard's resident count.

```json
{
  "code": 200,
  "message": "Residents fetched successfully",
  "result": [
    {
      "id": "c9e2b4d7-1f35-4a88-b6c0-7d3e5a1f2b63",
      "fullName": "Nguyen Van A",
      "email": "a@example.com",
      "phoneNumber": "0900000001",
      "dateOfBirth": "2004-05-06T00:00:00",
      "studentCode": "SV-001",
      "isActive": true,
      "createdAt": "2026-11-14T03:25:41"
    }
  ]
}
```

| Field | Type | Notes |
|---|---|---|
| `id` | string | account id; the same value as `userId` in assignments, documents and transfers |
| `fullName`, `email` | string | |
| `phoneNumber`, `dateOfBirth` | string or null | |
| `studentCode` | string or null | from the student profile; null when there is no profile |
| `isActive` | boolean | false while the account is not activated or is locked. Only Admin can change it |
| `createdAt` | string or null | server-local date-time |

- Listed: every account with the `User` role that is **not** also Admin, Staff or Manager, including
  inactive accounts (for example applicants waiting for a room). No roles and no operating accounts
  are returned.
- Ordered by `fullName`. Not paged.
- If an assignment or document references an id missing from this directory, display the resident
  as unknown.

## My notifications

`GET /api/users/me/notifications?page=0&size=20` — **User**

Use it for the student bell instead of `GET /api/notifications/logs` (Admin and Staff only).

| Parameter | Default | Rules |
|---|---|---|
| `page` | 0 | 0-based; negative values become 0 |
| `size` | 20 | limited to 1–100 |
| `unreadOnly` | false | When true, return unread incident notices |

```json
{
  "code": 200,
  "message": "Notifications fetched successfully",
  "result": {
    "content": [
      {
        "id": "7a0c2f0e-5b2a-4a51-9d0f-2f1f0e1c9a11",
        "type": "GENERAL",
        "title": "Water maintenance",
        "message": "Water is off on Friday from 09:00 to 11:00.",
        "createdAt": "2026-12-02T07:15:30.123456Z"
      }
    ],
    "totalElements": 1,
    "totalPages": 1,
    "number": 0,
    "size": 20
  }
}
```

(`result` is a Spring page; it has more paging members than the ones shown.)

| Field | Type | Notes |
|---|---|---|
| `id` | string | opaque and stable; do not parse it |
| `type` | string | `GENERAL` for a staff notice, `INCIDENT` for a public incident update |
| `title`, `message` | string or null | |
| `createdAt` | string | UTC, ends in `Z`; convert to local time for display |

- Newest first. Only notices addressed to the signed-in account: sent to its email or account id,
  directly or through an audience that resolved to it. A notice stays with the account if its email
  changes later.
- A notice sent over two channels at once appears once.
- Delivery status is not exposed and does not filter the list.
- Historic notices addressed by account id can appear in the inbox. Historic email-only notices
  remain in the staff log. Older notice bodies are displayed as stored.
- This inbox combines staff notices and public incident updates. The announcements feed remains at
  `GET /api/announcements`.
- Incident entries add `incidentId`, `incidentCode`, `status`, `kind` and `readAt`. Poll
  `GET /api/users/me/notifications/unread-count` for the unread incident count. Send the opaque ID
  to `POST /api/users/me/notifications/{noticeId}/read` to mark an incident entry read. The full
  response and polling contract is in the [Phase 3 incident API](phase3-incidents.md).

Render an unknown `type` with `title` and `message`, and ignore unrecognized fields.

## My roommates

`GET /api/users/me/roommates` — **User**

```json
{
  "code": 200,
  "message": "Roommates fetched successfully",
  "result": [
    { "fullName": "Tran Thi B", "avatar": null }
  ]
}
```

- Only people whose stay in the same room has started and not ended, while yours has too. You are
  excluded. If legacy stays overlap, the most recently started current stay defines your room.
- Name and photo only; `avatar` is a URL or null (show initials then).
- No current room, a stay that has not started, or living alone: an empty list, not an error.
- Ordered by name. There is no id; do not link to a profile.

For the home page: take the room from `GET /api/users/me/current-room` and its floor and block from
the building tree, and load roommates separately so that a roommate error does not hide the room.
Stop calling `GET /api/room-assignments` and `GET /api/users` there.

## Manager: own profile and password

These routes are for **Manager**. Use them in the Manager profile and security screens.

| Method and path | Body |
|---|---|
| `GET /api/users/me/profile` | |
| `PUT /api/users/me/profile` | `fullName`, `phoneNumber`, `dateOfBirth`, `gender`, `email` (all optional) |
| `PUT /api/users/me/update-password` | `oldPassword`, `newPassword`, `confirmPassword` (all required) |

- Profile reads and updates return `id`, `fullName`, `email`, `phoneNumber`, `dateOfBirth`, `gender`,
  `avatar`, `isActive`, `roles`, `createdAt`, and `updatedAt`. Dates use server-local ISO format.
- Send only editable fields in the profile request. `roles` may be omitted or repeat the current
  roles. A role change or inline password update is `403`.
- A wrong or missing `oldPassword`, or a `confirmPassword` that differs, is `400`. The management
  area's security tab does not send `confirmPassword` today and must.
- The password route returns `200` with an empty result on success.
- Keep announcements, the building tree, notification logs and other people's account routes out
  of the Manager UI. Those requests return `403`.
