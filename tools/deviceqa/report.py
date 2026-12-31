#!/usr/bin/env python3
"""Read the unedited device jobs. Return nonzero on any failed or missing suite result."""
from __future__ import annotations

import argparse
import csv
import re
import sys
from pathlib import Path

SUITES = {
    "full": {"appearance": "style", "rapid": "stress", "http": "rejection",
             "landscape": "adaptive", "large": "adaptive"},
    "repeat": {"style": "style", "stress": "stress"},
    "font": {"large": "adaptive"},
    "monkey": {"monkey": "monkey"},
}


def read(file: Path) -> str:
    return file.read_text(errors="replace") if file.is_file() else ""


def extract(text: str, pattern: str) -> str:
    match = re.search(pattern, text, re.MULTILINE)
    return match[1] if match else ""


def result(log: str, job: str) -> tuple[str, str]:
    if not log:
        return "INCOMPLETE", "no log"
    if job == "monkey":
        success = "Events injected: 200" in log and "// Monkey finished" in log
        errors = re.search(r"// (?:ANR|CRASH)|Monkey aborted", log)
        dropped = extract(log, r"^:Dropped: (.*)")
        return ("COMPLETE" if success and not errors else "FAIL"), dropped
    message = extract(log, r"^INSTRUMENTATION_RESULT: failure=(.+)")
    if message:
        return "FAIL", message
    actions = extract(log, rf"^INSTRUMENTATION_RESULT: result=PASS {job} actions=(\d+)$")
    if not actions or "INSTRUMENTATION_CODE: -1" not in log:
        return "INCOMPLETE", "missing explicit successful completion"
    if job == "stress":
        cycles = re.findall(r"PASS verified studio cycle (\d+)", log)
        if cycles != [str(i) for i in range(1, 9)] or "PASS ten appearance round trips" not in log:
            return "FAIL", "missing checkpoints"
    return "PASS", actions + " actions"


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("runs", nargs="+", help="full=directory, repeat=directory, font=directory or monkey=directory")
    args = parser.parse_args()
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(["directory", "job", "outcome", "detail", "verified_cycles", "refreshed_selections",
                     "process_frames", "process_janky", "process_p95_ms", "app_log_matches"])
    failed = False
    for spec in args.runs:
        kind, _, raw = spec.partition("=")
        path = Path(raw)
        if kind not in SUITES or not raw or not path.is_dir():
            parser.error("Unrecognized run or missing directory " + spec)
        frames = read(path / "frames.txt")
        metrics = [extract(frames, p) for p in (r"^Total frames rendered: (\d+)", r"^Janky frames: (\d+)",
                                                r"^95th percentile: (\d+)ms")]
        checks = [path / name for name in ("crash-matches.txt", "event-matches.txt")]
        events = str(sum(len(read(f).splitlines()) for f in checks)) if all(f.exists() for f in checks) else ""
        failed |= bool(events and int(events)) or (kind != "font" and not events)
        for filename, job in SUITES[kind].items():
            text = read(path / (filename + ".log"))
            outcome, detail = result(text, job)
            failed |= outcome not in ("PASS", "COMPLETE")
            # Frame samples are per process. Count the same sample only once per directory.
            row_metrics = metrics if job in ("monkey", "stress") else ["", "", ""]
            writer.writerow([path.name, filename, outcome, detail, text.count("PASS verified studio cycle "),
                             text.count("(refreshed)"), *row_metrics, events])
    return int(failed)


if __name__ == "__main__":
    raise SystemExit(main())
