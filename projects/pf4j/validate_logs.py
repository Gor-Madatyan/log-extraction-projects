#!/usr/bin/env python3
"""Check an extracted log directory against the schema and the cross-file invariants.

Usage: validate_logs.py <dir containing app-logs.jsonl and harness-logs.jsonl>

Schema validation needs the `jsonschema` package; the invariant checks run without it.
"""
import collections
import json
import pathlib
import sys

SCHEMA = pathlib.Path(__file__).resolve().parent / "schema" / "log-record.schema.json"


def load(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def main(directory):
    directory = pathlib.Path(directory)
    files = {"app": load(directory / "app-logs.jsonl"), "harness": load(directory / "harness-logs.jsonl")}
    errors = []

    try:
        import jsonschema
        validator = jsonschema.Draft202012Validator(
            json.loads(SCHEMA.read_text()), format_checker=jsonschema.Draft202012Validator.FORMAT_CHECKER)
        for stream, records in files.items():
            for r in records:
                for e in validator.iter_errors(r):
                    errors.append(f"{stream} seq={r.get('seq')}: schema: {e.message}")
    except ImportError:
        print("jsonschema not installed: skipping schema validation")

    records = files["app"] + files["harness"]
    for stream, recs in files.items():
        for r in recs:
            if r["stream"] != stream:
                errors.append(f"seq={r['seq']}: stream={r['stream']} found in {stream} file")
            if (r["origin"] == "app") != (stream == "app"):
                errors.append(f"seq={r['seq']}: origin={r['origin']} in {stream} file")

    run_ids = {r["run_id"] for r in records}
    if len(run_ids) != 1:
        errors.append(f"expected one run_id, found {run_ids}")
    seqs = sorted(r["seq"] for r in records)
    if seqs != list(range(1, len(seqs) + 1)):
        errors.append("seq values across both files are not unique and contiguous from 1")

    # every session a record points to is delimited by lifecycle records
    lifecycle = collections.defaultdict(set)
    for r in files["harness"]:
        if r["lifecycle"] and r["test"]:
            lifecycle[r["test"]["test_execution_id"] or r["test"]["class_execution_id"]].add(r["lifecycle"]["event"])
    for r in records:
        scope, sid = r["session"]["scope"], r["session"]["session_id"]
        if scope == "run":
            if sid != r["run_id"] or r["test"] is not None:
                errors.append(f"seq={r['seq']}: inconsistent run-scope session")
            continue
        t = r["test"]
        expected = t["test_execution_id"] if scope == "test" else t["class_execution_id"]
        if sid != expected:
            errors.append(f"seq={r['seq']}: session_id does not match test context")
        needed = {"test_started", "test_finished"} if scope == "test" else {"class_started", "class_finished"}
        if not needed <= lifecycle[sid]:
            errors.append(f"seq={r['seq']}: session {sid} lacks {needed - lifecycle[sid]}")

    ordered = sorted(records, key=lambda r: r["seq"])
    if [r["timestamp"] for r in ordered] != sorted(r["timestamp"] for r in ordered):
        errors.append("timestamps are not monotonic in seq order")
    events = [r["lifecycle"]["event"] for r in ordered if r["lifecycle"]]
    if not events or events[0] != "run_started" or events[-1] != "run_finished":
        errors.append("run is not delimited by run_started ... run_finished")

    print(f"app records:     {len(files['app'])}")
    print(f"harness records: {len(files['harness'])}  "
          f"{dict(collections.Counter((r['origin'], r['source_type']) for r in files['harness']))}")
    tests = {r["test"]["test_execution_id"] for r in records if r["session"]["scope"] == "test"}
    app_tests = {r["test"]["test_execution_id"] for r in files["app"] if r["session"]["scope"] == "test"}
    print(f"test sessions:   {len(tests)} ({len(app_tests)} with app logs)")
    print(f"app sessions by scope: {dict(collections.Counter(r['session']['scope'] for r in files['app']))}")
    print(f"distinct app statements: {len({r['statement_id'] for r in files['app']})}")
    if errors:
        print(f"\n{len(errors)} problem(s):")
        for e in errors[:50]:
            print("  " + e)
        return 1
    print("\nOK: schema and invariants hold")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "."))
