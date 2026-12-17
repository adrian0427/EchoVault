"""Offline tests of both live-tool modes; all HTTP, AWS subprocesses, time, and sleeps are mocked."""
import contextlib
import datetime as dt
import importlib.util
import io
import json
from pathlib import Path
import types
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location("smoke_tool", Path(__file__).with_name("smoke-test.py"))
smoke = importlib.util.module_from_spec(spec)
spec.loader.exec_module(smoke)
NOW = dt.datetime(2030, 1, 1, tzinfo=dt.timezone.utc)
ID = "550e8400-e29b-41d4-a716-446655440000"


class FixedDateTime(dt.datetime):
    @classmethod
    def now(cls, tz=None):
        return NOW


class SmokeToolTest(unittest.TestCase):
    def test_legacy_and_scheduled_flows_without_external_io(self):
        for mode in ("legacy", "scheduled"):
            with self.subTest(mode=mode):
                self.run_mode(mode)

    def run_mode(self, mode):
        created = []
        aws_calls = []
        listing_reads = []
        status = "LOCKED" if mode == "scheduled" else "PENDING"
        headers = {"Access-Control-Allow-Origin": "http://localhost:5173", "Cache-Control": "no-store",
                   "Access-Control-Allow-Methods": "GET,POST,OPTIONS", "Access-Control-Allow-Headers": "Content-Type,X-Demo-User"}
        outputs = {key: key for key in ("CapsuleTableName", "CreateCapsuleLogGroupName", "ListCapsulesLogGroupName",
                   "CapsuleScheduleGroupName", "UnlockCapsuleFunctionArn", "SchedulerExecutionRoleArn", "UnlockCapsuleLogGroupName")}

        class Response:
            def __init__(self, body, code=200):
                self.status, self.headers, self.body = code, headers, body
            def read(self):
                return json.dumps(self.body).encode()
            def __enter__(self):
                return self
            def __exit__(self, *args):
                pass

        def error(code, name):
            raise smoke.urllib.error.HTTPError("https://api.invalid", code, "sanitized", headers,
                                              io.BytesIO(json.dumps({"code": name}).encode()))

        def urlopen(request, timeout):
            self.assertEqual(30, timeout)
            if request.method == "OPTIONS":
                return Response({})
            user = request.get_header("X-demo-user")
            if user not in ("user1", "user2"):
                return error(400, "INVALID_DEMO_USER")
            if request.method == "GET":
                projected_status = status
                if created and user == "user2":
                    listing_reads.append(True)
                    if mode == "scheduled" and len(listing_reads) == 1:
                        projected_status = "PENDING"  # Creation can project before the LOCKED update.
                return Response([dict(id=ID, title=created[0]["title"], sender="user1",
                                      unlockDateTime=created[0]["unlockDateTime"], status=projected_status)] if created and user == "user2" else [])
            if not request.get_header("Content-type", "").startswith("application/json"):
                return error(415, "UNSUPPORTED_MEDIA_TYPE")
            try:
                data = json.loads(request.data)
            except ValueError:
                return error(400, "INVALID_JSON")
            try:
                unlock = dt.datetime.fromisoformat(data["unlockDateTime"].replace("Z", "+00:00"))
            except ValueError:
                return error(400, "VALIDATION_ERROR")
            if unlock <= NOW or (mode == "scheduled" and unlock < NOW + dt.timedelta(seconds=120)):
                return error(400, "VALIDATION_ERROR")
            created.append(data)
            return Response(dict(id=ID, title=data["title"], recipient="user2", unlockDateTime=data["unlockDateTime"], status=status), 201)

        def aws(command, **kwargs):
            aws_calls.append(command)
            service, operation = command[1:3]
            if service == "cloudformation":
                result = {"Stacks": [{"Outputs": [{"OutputKey": k, "OutputValue": v} for k, v in outputs.items()]}]}
            elif service == "dynamodb":
                unlock = dt.datetime.fromisoformat(created[0]["unlockDateTime"].replace("Z", "+00:00"))
                result = {"Item": {k: {"S": v} for k, v in dict(capsuleId=ID, senderId="user1", recipientId="user2",
                    title=created[0]["title"], message=created[0]["message"], createdAt=NOW.isoformat(), status=status,
                    unlockDateTime=unlock.strftime("%Y-%m-%dT%H:%M:%S.") + f"{unlock.microsecond:06d}000Z").items()}}
            elif service == "scheduler":
                unlock = dt.datetime.fromisoformat(created[0]["unlockDateTime"].replace("Z", "+00:00"))
                effective = unlock.replace(second=0, microsecond=0)
                if effective != unlock:
                    effective += dt.timedelta(minutes=1)
                result = {"Name": "echovault-" + ID, "GroupName": outputs["CapsuleScheduleGroupName"],
                    "ScheduleExpression": "at(" + effective.strftime("%Y-%m-%dT%H:%M:%S") + ")", "ScheduleExpressionTimezone": "UTC",
                    "State": "ENABLED", "FlexibleTimeWindow": {"Mode": "OFF"}, "ActionAfterCompletion": "DELETE",
                    "Target": {"Arn": outputs["UnlockCapsuleFunctionArn"], "RoleArn": outputs["SchedulerExecutionRoleArn"],
                      "Input": json.dumps({"schemaVersion": 1, "capsuleId": ID}),
                      "RetryPolicy": {"MaximumRetryAttempts": 3, "MaximumEventAgeInSeconds": 300}}}
            elif service == "logs":
                result = {"events": []}
            else:
                self.fail("Unexpected subprocess")
            return types.SimpleNamespace(returncode=0, stdout=json.dumps(result))

        with patch.object(smoke.urllib.request, "urlopen", side_effect=urlopen), \
             patch.object(smoke.subprocess, "run", side_effect=aws), \
             patch.object(smoke.time, "sleep"), patch.object(smoke.dt, "datetime", FixedDateTime), \
             patch("sys.argv", ["smoke-test.py", "--api-url", "https://api.invalid/api/capsules", "--creation-mode", mode,
                                "--unlock-delay-seconds", "240"]), contextlib.redirect_stdout(io.StringIO()) as output:
            smoke.main()
        self.assertEqual(1, len(created), "No second successful POST or automatic creation retry")
        self.assertNotIn(created[0]["message"], output.getvalue())
        self.assertEqual(mode == "scheduled", any(call[1] == "scheduler" for call in aws_calls))
        if mode == "scheduled":
            self.assertIn("does NOT unlock", output.getvalue())


if __name__ == "__main__":
    unittest.main()
