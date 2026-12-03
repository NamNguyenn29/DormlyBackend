# Phase 3 capstone demo

The fixture uses fictional accounts and fixed timestamps. It is installed explicitly in the disposable local SQL Server database named `dormly_kpi_demo`. It runs in one transaction, rejects other database names, and treats a completed rerun as a no-op. Use a fresh database if you want to replay the initial state after editing the demo through the app.

## Load and verify

Set up the local `.env` from [.env.example](../../.env.example). From the repository root, start a separate local Compose project. Stop any local stack already using its SQL Server, Redis or Kafka ports before starting this project.

```bash
export DB_NAME=dormly_kpi_demo
export JWT_SECRET="$(openssl rand -hex 32)"
docker compose -p dormly-kpi-demo up -d sqlserver sqlserver-init redis kafka
docker compose -p dormly-kpi-demo run --build -d --name dormly-kpi-demo-api \
  -p 127.0.0.1:18093:8080 -e SPRING_PROFILES_ACTIVE=test \
  -e GOOGLE_CLIENT_ID=demo-local -e GOOGLE_CLIENT_SECRET=demo-local \
  -e MANAGEMENT_HEALTH_MAIL_ENABLED=false backend
docker logs -f dormly-kpi-demo-api
```

After the backend logs that it has started, run the loader and smoke test in another terminal.

```bash
docker compose -p dormly-kpi-demo exec -T sqlserver bash -c \
  'exec /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -P "$MSSQL_SA_PASSWORD" -C -b -d dormly_kpi_demo -i /dev/stdin' \
  < docs/demo/phase3-kpi.sql
python3 docs/demo/verify-phase3-kpi.py --base-url http://127.0.0.1:18093
```

The loader reports 5 tickets, 7 cycles, 5 closures, 3 reopen requests, 2 incidents, 6 updates and 9 notices. Run the same loader command again to verify that it reports the fixture is already installed. The smoke script uses Python 3.9+ and the standard library. It signs in over HTTP, compares paginated rows to aggregates, and emits the observed aggregate payloads. It also checks a Manager's aggregate-only access, a student's denied report and outside-area incident access, anonymous requests, dates, empty results, and the deadline boundary.

The demo email addresses are `kpi.staff@dormly.example`, `kpi.admin@dormly.example`, `kpi.manager@dormly.example`, and `kpi.linh@dormly.example`. The fixture password is `DormlyDemo!2026`. To remove the demo containers, run `docker rm -f dormly-kpi-demo-api` and `docker compose -p dormly-kpi-demo down`. The demo volume remains available for another session.

## Fixed dashboard inputs

Use `from=2026-11-22T00:00:00Z`, `to=2026-12-03T00:00:00Z`, and `asOf=2026-12-02T12:00:00Z`. Add `cohort=DEMO` to ticket requests. The [KPI API contract](../api/phase3-kpis.md) lists the aggregate and detail routes.

| Ticket KPI | Expected at the fixed cutoff |
| --- | --- |
| First business response | 120 minutes median, 5 samples. The auto notice on KPI-DEMO-1 occurs 10 minutes after creation and its first human response at 120 minutes. |
| First / latest resolution | 720 / 1440 minutes median, 3 samples each. KPI-DEMO-1 has 3 cycles, with 720 minutes to first resolution and 2940 to latest. |
| Response / cycle SLA | 1 breach / 4 eligible responses (25%), 0 / 5 eligible cycles. The response on KPI-DEMO-5 already exists but its deadline is in the future. Two cycle deadlines are also still in the future. |
| Ticket SLA | 1 of 4 eligible tickets breached. Across the 4 tickets, 1 of 9 eligible obligations breached. KPI-DEMO-2 is the single breach. |
| Reopens | 4 eligible closures on 3 tickets. There are 3 requests on 2 tickets (2/3) and 2 approvals on 1 ticket (1/3). One request is pending review. KPI-DEMO-1's last closure is too recent for the denominator. |
| Rework | 0 of 3 eligible tickets requested pre-closure rework. |
| Closure modes | 5 closures across 3 tickets. 2 confirmed by residents, 1 automatic and 2 by Admin with a reason. |
| Backlog | 1 open and unassigned, 1 in progress with 2 assignees. Both are Low priority. 1 is under one day old in room B101 and 1 is between 3 and 7 days in room A101. One closed ticket is awaiting reopen review. |

| Incident KPI | Expected at the fixed cutoff |
| --- | --- |
| First public notice | Detection-to-publication median of 900 seconds across 2 incidents. Creation-to-publication median of 0 seconds across 2. |
| Update promises | 2 on time, 1 late, 1 pending. On-time rate 2/3. An intervening internal note does not satisfy the promise. |
| Audience | 3 affected incident–resident pairs across 2 measured incidents, 3 distinct inbox recipients, 1 account marked read, 9 sent notices. |
| Restore | 6900 seconds from detection across 1 restored incident. No earlier linked-ticket sample. |

The following filters can be used in a demo UI or in curl requests with a bearer token. The same expectations are checked by the HTTP script.

| Filter added to the fixed inputs | Expected |
| --- | --- |
| Ticket `buildingNodeId=da320000-0000-0000-0000-000000000001&priority=LOW&assigneeId=da300000-0000-0000-0000-000000000002` | Only KPI-DEMO-4 remains in backlog. The block filter finds its descendant room. |
| Ticket `unassigned=true` | Only KPI-DEMO-5 remains in this cohort, with no eligible baseline deadline yet. |
| Ticket `from=2026-11-23T08:00:00Z&to=2026-11-24T08:00:00Z` | The first-response cohort contains KPI-DEMO-2 only. The bounds include its creation and exclude KPI-DEMO-3 at `to`. |
| Incident `areaNodeId=da320000-0000-0000-0000-000000000003` | Only the floor A1 water incident overlaps room A101. It affected 2 residents. Adding `type=WIFI` yields an empty cohort. |
| Incident `type=WIFI` | 1 affected resident, 0 read accounts, and a null on-time rate while the only promise is pending. Set `asOf=2026-12-02T13:00:01Z` to observe the expired promise. |
