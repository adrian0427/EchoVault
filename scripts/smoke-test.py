#!/usr/bin/env python3
"""Post-approval live checks: one synthetic capsule, no POST retries or deletion. Scheduled mode also submits an invalid near-term request."""

import argparse
import datetime as dt
import json
import subprocess
import time
import urllib.error
import urllib.request
import uuid


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api-url", required=True, help="Stack output URL ending in /api/capsules")
    parser.add_argument("--profile", default="echovault")
    parser.add_argument("--region", default="us-east-2")
    parser.add_argument("--stack-name", default="echovault-dev")
    parser.add_argument("--origin", default="http://localhost:5173")
    parser.add_argument("--expect-empty", action="store_true", help="Use only for a verified fresh recipient dataset")
    parser.add_argument("--expect-denied", action="store_true", help="GET-only check from a genuinely unapproved network; creates no data")
    parser.add_argument("--creation-mode", choices=("legacy", "scheduled"), default="legacy",
                        help="legacy preserves Sprint 1 PENDING checks; scheduled expects LOCKED and inspects Scheduler")
    parser.add_argument("--unlock-delay-seconds", type=int, default=86400,
                        help="Future timestamp delay; use at least 180 in scheduled mode (for example 240)")
    args = parser.parse_args()
    if args.unlock_delay_seconds < (180 if args.creation_mode == "scheduled" else 1):
        parser.error("Unlock delay must be positive and at least 180 seconds in scheduled mode")
    expected_status = "LOCKED" if args.creation_mode == "scheduled" else "PENDING"
    if not args.api_url.startswith("https://") or not args.api_url.endswith("/api/capsules"):
        parser.error("Use the HTTPS endpoint from the stack outputs")

    def check(condition, description):
        if not condition:
            raise AssertionError(description)

    def aws(*command):
        result = subprocess.run(["aws", *command, "--profile", args.profile, "--region", args.region,
                                 "--output", "json", "--no-cli-pager"], capture_output=True, text=True)
        # Avoid printing raw command output, item data, or authentication diagnostics.
        check(result.returncode == 0, "AWS read failed: " + command[0] + " " + command[1])
        return json.loads(result.stdout)

    def request(method="GET", user="user2", body=None, content_type=None, extra_headers=None):
        time.sleep(0.3)  # Keep demonstration traffic below the configured per-method rate.
        headers = {"Origin": args.origin}
        if user is not None:
            headers["X-Demo-User"] = user
        if content_type:
            headers["Content-Type"] = content_type
        headers.update(extra_headers or {})
        payload = body.encode("utf-8") if body is not None else None
        call = urllib.request.Request(args.api_url, data=payload, headers=headers, method=method)
        try:
            with urllib.request.urlopen(call, timeout=30) as response:
                return response.status, dict(response.headers.items()), response.read().decode("utf-8")
        except urllib.error.HTTPError as error:
            return error.code, dict(error.headers.items()), error.read().decode("utf-8")

    if args.expect_denied:
        check(request()[0] == 403, "Unapproved source network must receive 403")
        print("PASS: GET denied from this network. No capsule created.")
        return

    start_ms = int(time.time() * 1000)
    marker = "ev-smoke-" + uuid.uuid4().hex
    private = "Synthetic private message " + marker
    print("Synthetic run:", marker, flush=True)

    def application(result, status):
        actual, headers, raw = result
        check(actual == status, "Unexpected HTTP status: expected " + str(status) + ", received " + str(actual))
        lower = {key.lower(): value for key, value in headers.items()}
        check(lower.get("access-control-allow-origin") == args.origin, "Application CORS origin mismatch")
        check(lower.get("cache-control") == "no-store", "Missing no-store header")
        check(private not in raw, "Private synthetic contents appeared in an API response")
        return json.loads(raw)

    def metadata(records):
        check(isinstance(records, list), "Listing must be an array")
        for record in records:
            check(set(record) == {"id", "title", "sender", "unlockDateTime", "status"}, "Unexpected metadata fields")
            check(record["status"] in {"PENDING", "LOCKED", "UNLOCKED"}, "Unsupported status")
        times = [dt.datetime.fromisoformat(record["unlockDateTime"].replace("Z", "+00:00")) for record in records]
        check(times == sorted(times), "Listing is not ordered by unlock time")

    initial = application(request(), 200)
    metadata(initial)
    if args.expect_empty:
        check(initial == [], "Recipient already has capsules; do not expect an empty dataset")
    else:
        print("Initial recipient count:", len(initial), "(empty-array assertion not requested)")

    future = dt.datetime.now(dt.timezone.utc) + dt.timedelta(seconds=args.unlock_delay_seconds)
    timestamp = future.isoformat(timespec="microseconds").replace("+00:00", "Z")
    data = {"title": marker, "message": private, "recipient": "user2", "unlockDateTime": timestamp}
    created = application(request("POST", "user1", json.dumps(data), "application/json; charset=utf-8"), 201)
    check(set(created) == {"id", "title", "recipient", "unlockDateTime", "status"}, "Unexpected creation fields")
    capsule_id = created["id"]
    uuid.UUID(capsule_id)
    print("Created capsule ID (retain for manual cleanup):", capsule_id, flush=True)
    check(created["status"] == expected_status and created["recipient"] == "user2" and created["title"] == marker,
          "Creation attributes mismatch")
    check(dt.datetime.fromisoformat(created["unlockDateTime"].replace("Z", "+00:00")) == future,
          "Creation response unlock time mismatch")

    if args.creation_mode == "scheduled":
        # Only after a LOCKED success confirms the scheduled API is active; do not probe
        # near-term creation against the legacy API, where it could create another record.
        near = dict(data, unlockDateTime=(dt.datetime.now(dt.timezone.utc) + dt.timedelta(seconds=60)).isoformat())
        error = application(request("POST", "user1", json.dumps(near), "application/json"), 400)
        check(error.get("code") == "VALIDATION_ERROR", "Near-term validation mismatch")

    outputs = aws("cloudformation", "describe-stacks", "--stack-name", args.stack_name)["Stacks"][0]["Outputs"]
    outputs = {item["OutputKey"]: item["OutputValue"] for item in outputs}
    if args.creation_mode == "scheduled":
        group = outputs["CapsuleScheduleGroupName"]
        schedule_name = "echovault-" + capsule_id
        schedule = aws("scheduler", "get-schedule", "--group-name", group, "--name", schedule_name)
        effective = future.replace(second=0, microsecond=0)
        if effective != future:
            effective += dt.timedelta(minutes=1)
        check(schedule.get("Name") == schedule_name and schedule.get("GroupName") == group, "Schedule identity mismatch")
        check(schedule.get("ScheduleExpression") == "at(" + effective.strftime("%Y-%m-%dT%H:%M:%S") + ")", "Effective expression mismatch")
        check(schedule.get("ScheduleExpressionTimezone") == "UTC" and schedule.get("State") == "ENABLED", "Schedule timezone/state mismatch")
        check(schedule.get("FlexibleTimeWindow", {}).get("Mode") == "OFF" and schedule.get("ActionAfterCompletion") == "DELETE", "Schedule window/completion mismatch")
        target = schedule.get("Target", {})
        check(target.get("Arn") == outputs["UnlockCapsuleFunctionArn"] and target.get("RoleArn") == outputs["SchedulerExecutionRoleArn"], "Target/role mismatch")
        check(json.loads(target.get("Input", "null")) == {"schemaVersion": 1, "capsuleId": capsule_id}, "Target payload mismatch")
        check(target.get("RetryPolicy") == {"MaximumRetryAttempts": 3, "MaximumEventAgeInSeconds": 300}, "Delivery retry configuration mismatch")
        print("Schedule inspected:", group, schedule_name, "effective UTC:", effective.isoformat(), flush=True)
        print("Observe scheduled_invocation_received in log group:", outputs["UnlockCapsuleLogGroupName"], flush=True)
        print("Automatic schedule deletion is expected after completion. The temporary target does NOT unlock; the capsule remains LOCKED.", flush=True)

    item = aws("dynamodb", "get-item", "--table-name", outputs["CapsuleTableName"], "--consistent-read",
               "--key", json.dumps({"capsuleId": {"S": capsule_id}})).get("Item", {})
    check(set(item) == {"capsuleId", "senderId", "recipientId", "title", "message", "createdAt", "unlockDateTime", "status"},
          "Stored field set mismatch")
    check(all(set(value) == {"S"} for value in item.values()), "All stored attributes must be strings")
    expected = {"capsuleId": capsule_id, "senderId": "user1", "recipientId": "user2", "title": marker,
                "message": private, "status": expected_status,
                "unlockDateTime": future.strftime("%Y-%m-%dT%H:%M:%S.") + f"{future.microsecond:06d}000Z"}
    check(all(item[key]["S"] == value for key, value in expected.items()), "Stored attributes mismatch")
    created_at = dt.datetime.fromisoformat(item["createdAt"]["S"].replace("Z", "+00:00"))
    check(abs((dt.datetime.now(dt.timezone.utc) - created_at).total_seconds()) < 300, "Stored creation time outside smoke-test window")

    # At most 30 listing attempts; wait for both creation and the status GSI projection.
    found = None
    for attempt in range(30):
        records = application(request(), 200)
        metadata(records)
        found = next((record for record in records if record["id"] == capsule_id), None)
        if found is not None and found["status"] == expected_status:
            break
        if attempt < 29:
            time.sleep(1)
    check(found is not None, "GSI did not expose created capsule within bounded retries")
    check(found["sender"] == "user1" and found["title"] == marker and found["status"] == expected_status, "Listed metadata mismatch")
    sender_records = application(request(user="user1"), 200)
    metadata(sender_records)
    check(not any(record["id"] == capsule_id for record in sender_records), "Recipient isolation failed")

    for timestamp in ("not-a-timestamp", (dt.datetime.now(dt.timezone.utc) - dt.timedelta(days=1)).isoformat()):
        invalid = dict(data, unlockDateTime=timestamp)
        error = application(request("POST", "user1", json.dumps(invalid), "application/json"), 400)
        check(error.get("code") == "VALIDATION_ERROR", "Timestamp error code mismatch")
    for user in (None, "invalid-user"):
        error = application(request(user=user), 400)
        check(error.get("code") == "INVALID_DEMO_USER", "Identity error code mismatch")
    check(application(request("POST", "user1", "{", "application/json"), 400).get("code") == "INVALID_JSON",
          "Malformed JSON error mismatch")
    check(application(request("POST", "user1", json.dumps(data), "text/plain"), 415).get("code") == "UNSUPPORTED_MEDIA_TYPE",
          "Content type error mismatch")

    for method in ("GET", "POST"):
        status, headers, _ = request("OPTIONS", user=None, extra_headers={
            "Access-Control-Request-Method": method, "Access-Control-Request-Headers": "Content-Type,X-Demo-User"})
        lower = {key.lower(): value for key, value in headers.items()}
        check(status in (200, 204), "Preflight failed")
        check(lower.get("access-control-allow-origin") == args.origin, "Preflight origin mismatch")
        check({"GET", "POST", "OPTIONS"}.issubset({value.strip() for value in lower.get("access-control-allow-methods", "").split(",")}),
              "Preflight methods mismatch")
        check({"content-type", "x-demo-user"}.issubset({value.strip().lower() for value in lower.get("access-control-allow-headers", "").split(",")}),
              "Preflight headers mismatch")

    # Allow ingestion time; inspect three times. Absence during this window is not a
    # proof against all future logging changes, so also review normal logs manually.
    log_outputs = ["CreateCapsuleLogGroupName", "ListCapsulesLogGroupName"]
    if args.creation_mode == "scheduled":
        log_outputs.append("UnlockCapsuleLogGroupName")
    for _ in range(3):
        time.sleep(5)
        for output_key in log_outputs:
            result = aws("logs", "filter-log-events", "--log-group-name", outputs[output_key],
                         "--start-time", str(start_ms), "--filter-pattern", json.dumps(private))
            check(not result.get("events"), "Private synthetic contents appeared in CloudWatch logs")
    print("PASS: allowed-network API, persistence, GSI, isolation, validation, privacy-window, and CORS checks.")
    print("Still required: denied-network/browser checks on approved IPv4 access; scheduled invocation must be verified separately.")
    print("No test data was deleted. Retain the capsule ID above for conditional cleanup.")


if __name__ == "__main__":
    main()
