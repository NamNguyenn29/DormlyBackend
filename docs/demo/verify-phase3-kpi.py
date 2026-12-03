#!/usr/bin/env python3
"""Reconcile the opt-in capstone fixture over HTTP with real signed-in accounts."""
import argparse
import json
import math
import statistics
import urllib.error
import urllib.parse
import urllib.request

TICKETS = "/api/tickets/metrics"
INCIDENTS = "/api/incidents/metrics"
AREA_A = "da320000-0000-0000-0000-000000000001"
ROOM_A = "da320000-0000-0000-0000-000000000003"
AREA_B = "da320000-0000-0000-0000-000000000004"
ROOM_B = "da320000-0000-0000-0000-000000000006"
STAFF_ID = "da300000-0000-0000-0000-000000000002"
ADMIN_ID = "da300000-0000-0000-0000-000000000001"
WIFI_ID = "da340000-0000-0000-0000-000000000002"
WINDOW = dict(from_="2026-11-22T00:00:00Z", to="2026-12-03T00:00:00Z", asOf="2026-12-02T12:00:00Z")


def check(actual, expected):
    if actual != expected:
        raise AssertionError(f"expected {expected!r}, observed {actual!r}")


def main(base):
    tokens = {}

    def request(path, role=None, params=None, body=None, status=200):
        query = urllib.parse.urlencode({"from" if key == "from_" else key: value
                                        for key, value in (params or {}).items()})
        url = base.rstrip("/") + path + ("?" + query if query else "")
        headers = {"Accept": "application/json"}
        if role:
            headers["Authorization"] = "Bearer " + tokens[role]
        if body is not None:
            headers["Content-Type"] = "application/json"
        call = urllib.request.Request(url, json.dumps(body).encode() if body is not None else None, headers)
        try:
            with urllib.request.urlopen(call, timeout=20) as response:
                check(response.status, status)
                return json.load(response)["result"]
        except urllib.error.HTTPError as error:
            if error.code != status:
                raise AssertionError(f"{error.code} for {url}: {error.read().decode()}") from error
            return None

    for role in ("staff", "manager", "admin", "linh"):
        auth = request("/api/v1/auth/login", body={"email": f"kpi.{role}@dormly.example",
                                                    "password": "DormlyDemo!2026"})
        tokens[role] = auth["accessToken"]

    def aggregate(path, role="staff", **changes):
        filters = WINDOW | ({"cohort": "DEMO"} if path == TICKETS else {}) | changes
        return request(path, role, filters)

    def records(path, metric, role="staff", status=200, **changes):
        filters = WINDOW | ({"cohort": "DEMO"} if path == TICKETS else {}) | changes | {"metric": metric}
        return request(path + "/records", role, filters, status=status)

    def rows(path, metric, **changes):
        page = records(path, metric, **changes)
        check(len(page["content"]), page["totalElements"])
        return page["content"]

    def codes(records_list):
        return {item["ticketCode"] for item in records_list}

    ticket = aggregate(TICKETS)
    check(aggregate(TICKETS, "manager"), ticket)
    check(aggregate(TICKETS, "admin"), ticket)
    for key, metric, expected_median, expected_count in (
        ("firstResponse", "FIRST_RESPONSE", 120.0, 5),
        ("firstResolution", "FIRST_RESOLUTION", 720.0, 3),
        ("latestResolution", "LATEST_RESOLUTION", 1440.0, 3),
    ):
        values = [r["calculatedValue"] for r in rows(TICKETS, metric) if r["included"]]
        check((ticket[key]["medianMinutes"], ticket[key]["sampleCount"]), (expected_median, expected_count))
        check((statistics.median(values), len(values)), (expected_median, expected_count))
    first = rows(TICKETS, "FIRST_RESPONSE")
    check(next(row["calculatedValue"] for row in first if row["ticketCode"] == "KPI-DEMO-1"), 120.0)
    cycle = rows(TICKETS, "RESOLUTION_SLA")
    check(len(cycle), 7)
    check(len({r["cycleId"] for r in cycle if r["ticketCode"] == "KPI-DEMO-1"}), 3)
    for key, metric, eligible, breached in (
        ("responseSla", "RESPONSE_SLA", 4, 1),
        ("resolutionSla", "RESOLUTION_SLA", 5, 0),
        ("ticketSla", "TICKET_SLA", 4, 1),
    ):
        detail = rows(TICKETS, metric)
        check((sum(r["included"] for r in detail), sum(r["breached"] for r in detail)), (eligible, breached))
        check(ticket[key]["breachRate"], breached / eligible)
        if metric == "TICKET_SLA":
            check(ticket[key]["eligibleTicketCount"], eligible)
            check(ticket[key]["breachedTicketCount"], breached)
            check(ticket[key]["obligationCount"], sum(r["obligationCount"] for r in detail))
            check(ticket[key]["obligationCount"], 9)
            check(ticket[key]["breachedObligationCount"], 1)
        else:
            check(ticket[key]["eligibleCount"], eligible)
            check(ticket[key]["breachedCount"], breached)
            check(ticket[key]["excludedCount"], len(detail) - eligible)
    future = next(row for row in rows(TICKETS, "RESPONSE_SLA") if row["ticketCode"] == "KPI-DEMO-5")
    check((future["respondedAt"], future["exclusionReason"]), ("2026-12-02T10:00:00Z", "NOT_YET_DUE"))
    only_b = dict(priority="HIGH")
    due_now, = rows(TICKETS, "RESPONSE_SLA", asOf="2026-11-23T09:00:00Z", **only_b)
    overdue, = rows(TICKETS, "RESPONSE_SLA", asOf="2026-11-23T09:00:01Z", **only_b)
    check((due_now["included"], due_now["breached"], overdue["included"], overdue["breached"]),
          (True, False, True, True))
    prep = aggregate(TICKETS, asOf="2026-11-24T04:00:00Z", category="MAINTENANCE", buildingNodeId=AREA_A)
    check((prep["firstResolution"]["medianMinutes"], prep["latestResolution"]["medianMinutes"],
           prep["backlog"]["inProgressCount"]), (720.0, 1500.0, 1))

    closure = rows(TICKETS, "CLOSURE")
    for key, reason, expected in (("studentConfirmedCount", "STUDENT_CONFIRMED", 2),
                                  ("autoClosedCount", "AUTO_CLOSED", 1),
                                  ("adminClosedCount", "ADMIN_CLOSED", 2)):
        check(ticket["closure"][key], expected)
        check(sum(row["closeReason"] == reason for row in closure), expected)
    check(ticket["closure"]["totalClosures"], len(closure))
    check(ticket["closure"]["distinctTicketCount"], 3)
    check(sum(bool(r["closeNote"]) for r in closure), 2)
    reopen = rows(TICKETS, "CLOSED_REOPEN")
    eligible = [row for row in reopen if row["included"]]
    requested = [row for row in eligible if row["reopenRequestId"]]
    approved = [row for row in requested if row["reopenStatus"] == "APPROVED"]
    check((len(eligible), len(requested), len(approved)), (4, 3, 2))
    check((len(codes(eligible)), len(codes(requested)), len(codes(approved))), (3, 2, 1))
    check(ticket["closedReopen"]["eligibleTicketCount"], 3)
    check(ticket["closedReopen"]["requestedTicketCount"], 2)
    check(ticket["closedReopen"]["approvedTicketCount"], 1)
    check(ticket["closedReopen"]["pendingCount"], 1)
    check(ticket["closedReopen"]["reopenRate"], 2 / 3)
    check(ticket["closedReopen"]["approvedReopenRate"], 1 / 3)
    rework = rows(TICKETS, "REWORK")
    check((ticket["rework"]["eligibleTicketCount"], ticket["rework"]["reworkEventCount"]), (3, 0))
    check(sum(r["included"] for r in rework), 3)

    backlog = ticket["backlog"]
    check((backlog["openCount"], backlog["inProgressCount"], backlog["unassignedCount"],
           backlog["closedAwaitingReviewCount"]), (1, 1, 1, 1))
    check(backlog["byPriority"]["LOW"], 2)
    check(backlog["byAge"], {"LT_1_DAY": 1, "DAYS_1_TO_3": 0, "DAYS_3_TO_7": 1, "DAYS_7_PLUS": 0})
    check({row["id"]: row["count"] for row in backlog["byArea"]}, {ROOM_A: 1, ROOM_B: 1})
    check({row["id"]: row["count"] for row in backlog["byAssignee"]}, {None: 1, STAFF_ID: 1, ADMIN_ID: 1})
    check(codes([r for r in rows(TICKETS, "BACKLOG") if r["included"]]), {"KPI-DEMO-4", "KPI-DEMO-5"})
    check(codes(rows(TICKETS, "BACKLOG", unassigned="true")), {"KPI-DEMO-5"})
    check(codes(rows(TICKETS, "BACKLOG", buildingNodeId=AREA_A, priority="LOW", assigneeId=STAFF_ID)), {"KPI-DEMO-4"})
    check(codes(rows(TICKETS, "BACKLOG", buildingNodeId=AREA_B)), {"KPI-DEMO-3", "KPI-DEMO-5"})
    check(codes(rows(TICKETS, "FIRST_RESPONSE", from_="2026-11-23T08:00:00Z", to="2026-11-24T08:00:00Z")),
          {"KPI-DEMO-2"})
    check(records(TICKETS, "CLOSURE", size=1)["totalElements"], 5)
    check(records(TICKETS, "CLOSURE", page=2147483647, size=100)["content"], [])
    check(aggregate(TICKETS, cohort="LIVE", buildingNodeId=AREA_A)["firstResponse"]["sampleCount"], 0)
    check(aggregate(TICKETS, from_="2026-12-03T01:00:00Z", to="2026-12-04T00:00:00Z")["firstResponse"]["medianMinutes"], None)

    incident = aggregate(INCIDENTS)
    check(aggregate(INCIDENTS, "manager"), incident)
    check(incident["incidentCount"], 2)
    check((incident["affectedResidentCount"], incident["affectedResidentSampleCount"], incident["readResidentCount"],
           incident["notifiedResidentCount"]), (3, 2, 1, 3))
    for key, metric, expected_median, expected_count in (
        ("firstNotice", "FIRST_NOTICE", 900.0, 2),
        ("createdToFirstNotice", "CREATED_TO_FIRST_NOTICE", 0.0, 2),
        ("restore", "RESTORE", 6900.0, 1),
    ):
        detail = rows(INCIDENTS, metric)
        values = [r["seconds"] for r in detail if r["included"]]
        check((incident[key]["medianSeconds"], incident[key]["sampleCount"]), (expected_median, expected_count))
        check((statistics.median(values), len(values)), (expected_median, expected_count))
        if metric == "FIRST_NOTICE":
            check(sum(r["affectedResidentCount"] for r in detail), 3)
    promises = rows(INCIDENTS, "UPDATE_PROMISES")
    check(len(promises), 4)
    check(sum(r["reason"] == "MET" for r in promises), 2)
    check(sum(r["reason"] == "LATE_UPDATE" for r in promises), 1)
    check(sum(r["reason"] == "PENDING" and not r["included"] for r in promises), 1)
    check(incident["updatePromises"]["eligibleCount"], 3)
    check(incident["updatePromises"]["missed"], 1)
    check(math.isclose(incident["updatePromises"]["rate"], 2 / 3), True)
    check(aggregate(INCIDENTS, areaNodeId=ROOM_A)["affectedResidentCount"], 2)
    check(aggregate(INCIDENTS, areaNodeId=ROOM_A, type="WIFI")["affectedResidentCount"], None)
    check(aggregate(INCIDENTS, to="2026-11-29T09:00:00Z")["incidentCount"], 0)
    check(aggregate(INCIDENTS, from_="2026-12-02T10:00:00Z")["incidentCount"], 1)
    check(aggregate(INCIDENTS, type="WIFI")["updatePromises"]["rate"], None)
    check(aggregate(INCIDENTS, type="WIFI", asOf="2026-12-02T13:00:01Z")["updatePromises"]["missed"], 1)

    for path, metric in [(TICKETS, "CLOSURE"), (INCIDENTS, "FIRST_NOTICE")]:
        for role, status in [("linh", 403), (None, 401)]:
            request(path, role, WINDOW, status=status)
            records(path, metric, role=role, status=status)
        records(path, metric, role="manager", status=403)
        check(records(path, metric, role="admin")["totalElements"], records(path, metric)["totalElements"])
    request("/api/users/me/incidents/" + WIFI_ID, "linh", status=403)
    request(TICKETS, "staff", WINDOW | {"cohort": "DEMO", "assigneeId": STAFF_ID, "unassigned": "true"}, status=400)

    overview = request("/api/analytics/overview", "manager")
    operations = request("/api/analytics/operations", "manager")
    check([row["change"] for row in operations["kpis"]], [None] * 4)
    check(overview["kpis"][5]["change"], None)
    print(json.dumps({"ticket": ticket, "incident": incident,
                      "checks": "Aggregate and record reconciliation, roles, area access and cutoff boundaries passed"},
                     ensure_ascii=False, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    main(parser.parse_args().base_url)
