"""Offline checks. No service or Docker daemon required."""

import io
import json
import os
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest.mock import patch

from arrival_report import load_rows, render_high, timely, verify_orders, verify_plan, verify_virtual
from arrivals import describe_arrivals, drive, write_sample


class LoadAccounting(unittest.TestCase):
    def setUp(self):
        self.rows = [
            (0, 200, "ok", 0, 1, 9, 10),
            (1, 200, "inventoryAvailable", 200, 1, 11, 12),
            (2, 0, "TimeoutError", 400, 1, 399, 400),
            (3, 0, "late", 600, 22, None, None),
            (4, 0, "full", 800, None, None, None),
        ]

    def test_missed_requests_and_partial_success(self):
        self.assertEqual(timely(self.rows, 10), 1)
        self.assertEqual(timely(self.rows, 9), 0)
        r = describe_arrivals(self.rows, 2)
        self.assertEqual(
            (r["planned"], r["sent"], r["ok"], r["partial"], r["dropped"]),
            (5, 3, 1, 1, 2),
        )
        self.assertEqual((r["p95"], r["http95"], r["complete_s"]), (400, 399, 0.5))

    def test_late_requests_do_not_reach_server(self):
        elapsed, samples = drive(1, 1, 1, lambda _: self.fail("unexpected execution"), late_ms=-1)
        r = describe_arrivals(samples, elapsed)
        self.assertEqual(r["counts"], {"0/late": 1})
        self.assertIsNone(r["p99"])

    def test_report_replays_samples(self):
        with tempfile.TemporaryDirectory() as d, redirect_stdout(io.StringIO()):
            path = Path(d)
            meta = write_sample(path, "capacity", self.rows, 1, name="test", duration=1, rate=5)
            self.assertEqual(load_rows(path, meta), self.rows)
            with self.assertRaises(ValueError):
                load_rows(path, dict(meta, p95=3))

    def test_same_total_with_different_order_ids_is_not_a_pass(self):
        checks = {
            "orders-cap-1-": dict(acknowledged=1, created=1, missing=0, unacknowledged=0),
            "audit-cap-1-": dict(actual={"COMMITTED": 1}, wrong=0, stock=0, quota=0, team=0),
        }
        rows = [(19, 200, "ok", 0, 0, 1, 1)]
        verify_orders(checks, 1, rows)
        checks["orders-cap-1-"].update(missing=1, unacknowledged=1)
        with self.assertRaises(ValueError):
            verify_orders(checks, 1, rows)

    def test_dubbo_executor_and_coverage(self):
        data = [
            dict(
                name="test",
                phase=phase,
                threads=threads,
                rate=rate,
                variant=variant,
                trial=trial,
                duration=3,
                delay=25 if rate == 420 else 0,
                workers=64,
                handlers=10,
                virtual_handlers=10 if threads is None else 0,
            )
            for phase, threads in [("native", None), ("fixed48", 48), ("fixed8", 8)]
            for variant in (["blocking", "direct", "manual"] if threads else ["blocking", "direct"])
            for rate in ([420] if threads == 8 else [300, 600, 420])
            for trial in (1, 2, 3)
        ]
        verify_virtual(data)
        with self.assertRaises(ValueError):
            verify_virtual(data[:-1])
        for field, value in [("virtual_handlers", 9), ("threads", 48), ("delay", 25)]:
            with self.assertRaises(ValueError):
                verify_virtual([dict(data[0], **{field: value}), *data[1:]])

    def test_high_windows_need_explicit_stop_evidence(self):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d)
            records = []
            for phase in ("native", "fixed48"):
                name = f"{phase}-direct-1-600"
                records.append(
                    dict(
                        name=name,
                        phase=phase,
                        variant="direct",
                        trial=1,
                        rate=600,
                        workers=64,
                        duration=3,
                        ok=0,
                        planned=1800,
                        sent=64,
                        dropped=1736,
                        partial=0,
                        complete_s=0.0,
                        p95=8000.0,
                    )
                )
                (path / (name + ".failed")).touch()
            (path / "high.jsonl").write_text("\n".join(map(json.dumps, records)))
            with patch("arrival_report.load_rows"):
                self.assertIn("失败，停止该组", "\n".join(render_high(path)))
                (path / (name + ".failed")).unlink()
                with self.assertRaises(ValueError):
                    render_high(path)

    def test_partial_runs_are_not_complete(self):
        for diag in [False, True]:
            with self.assertRaises(ValueError):
                verify_plan([], diag)


class OrderAudit(unittest.TestCase):
    def test_expected_totals_and_branch_states(self):
        with tempfile.TemporaryDirectory() as d, patch.dict(os.environ, RESULTS=d):
            import checks

            one = "COMMITTED ORDER_CONFIRMED ORDER_CONFIRMED CONFIRMED 1 1 1 1 0"
            with (
                patch.object(checks, "record"),
                patch.object(
                    checks,
                    "sql",
                    side_effect=[
                        one,
                        "0 0 0 0",
                        one,
                        "0 0 0 0",
                        one.replace("CONFIRMED", "RESERVED"),
                        "0 0 0 0",
                    ],
                ),
            ):
                checks.audit("test-", 1, timeout=0)
                with self.assertRaises(AssertionError):
                    checks.audit("test-", 2, timeout=0)
                with self.assertRaises(AssertionError):
                    checks.audit("test-", 1, timeout=0)


if __name__ == "__main__":
    unittest.main()
