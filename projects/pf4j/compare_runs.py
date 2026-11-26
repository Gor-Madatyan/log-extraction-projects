#!/usr/bin/env python3
"""Compare the logs of several runs of the same test selection, to see how deterministic they are.

Usage: compare_runs.py <run dir> <run dir> [<run dir> ...]

Each run dir holds app-logs.jsonl and harness-logs.jsonl. Records are aligned by seq. The report covers:

1. structure: same tests in the same order, and the same log statements (statement_id, level, phase) at
   every position;
2. which fields differ between runs, before and after replacing known random values (temp directories,
   UUIDs) with placeholders;
3. the remaining differences, grouped by test and statement, with the variant each run produced.
"""
import collections
import json
import pathlib
import re
import sys

# random values that differ by construction
TEMP_DIR = re.compile(r"/tmp/[A-Za-z0-9_.-]*?\d{6,}")
UUID = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
IDENTITY_HASH = re.compile(r"@[0-9a-f]{4,8}\b")

# fields that are meant to differ per run
PER_RUN_FIELDS = {"record_id", "run_id", "timestamp"}
CONTENT_FIELDS = ["stream", "origin", "source_type", "level", "logger", "message", "template", "params",
                  "statement_id", "caller", "thread", "exception", "mdc"]


def normalise(text):
    return UUID.sub("<UUID>", TEMP_DIR.sub("<TMP>", text))


def load(run_dir):
    records = []
    for name in ("app-logs.jsonl", "harness-logs.jsonl"):
        with open(pathlib.Path(run_dir) / name, encoding="utf-8") as f:
            records += [json.loads(line) for line in f if line.strip()]
    return sorted(records, key=lambda r: r["seq"])


def test_name(record):
    t = record["test"]
    if not t:
        return "<run>"
    return t["class"].rsplit(".", 1)[-1] + ("#" + t["method"] if t["method"] else "")


def structure_key(r):
    t = r["test"] or {}
    return (r["stream"], r["origin"], r["source_type"], r["level"], r["statement_id"],
            t.get("unique_id"), t.get("class_unique_id"), t.get("phase"),
            r["lifecycle"] and r["lifecycle"]["event"], r["lifecycle"] and r["lifecycle"]["status"])


def dumps(value):
    return json.dumps(value, sort_keys=True)


def main(dirs):
    runs = [load(d) for d in dirs]
    n = len(runs)
    print(f"runs: {n}")
    for d, recs in zip(dirs, runs):
        app = sum(1 for r in recs if r["stream"] == "app")
        print(f"  {d}: {app} app + {len(recs) - app} harness records")

    if len({len(r) for r in runs}) > 1:
        print("\nrecord counts differ: runs cannot be aligned by seq")
        return 1
    size = len(runs[0])

    print("\n== structure")
    starts = [[r["test"]["unique_id"] for r in recs if r["lifecycle"] and r["lifecycle"]["event"] == "test_started"]
              for recs in runs]
    print(f"same tests in same order:              {all(s == starts[0] for s in starts)}")
    same = [k for k in range(size) if len({structure_key(recs[k]) for recs in runs}) == 1]
    print(f"positions with same statement/context: {len(same)} / {size}")

    print("\n== fields that differ at the same position (records affected)")
    for field in CONTENT_FIELDS + ["lifecycle.duration_ms", "lifecycle (other)"] + sorted(PER_RUN_FIELDS):
        def value(r):
            if field == "lifecycle.duration_ms":
                return r["lifecycle"] and r["lifecycle"]["duration_ms"]
            if field == "lifecycle (other)":
                return r["lifecycle"] and {k: v for k, v in r["lifecycle"].items() if k != "duration_ms"}
            return r[field]
        diff = sum(1 for k in range(size) if len({dumps(value(recs[k])) for recs in runs}) > 1)
        print(f"  {field:24} {diff}")

    varying = [k for k in range(size) if len({recs[k]["message"] for recs in runs}) > 1]
    after_norm = [k for k in varying if len({normalise(recs[k]["message"]) for recs in runs}) > 1]
    hash_records = sum(1 for r in runs[0] if IDENTITY_HASH.search(r["message"]))
    print("\n== message text")
    print(f"records whose message differs:              {len(varying)}")
    print(f"  ... still differing after normalisation:  {len(after_norm)}")
    print(f"records containing an identity hash (@1a2b): {hash_records}")

    # statements: stable / sometimes / always varying (app only)
    per_statement = collections.defaultdict(lambda: [0, 0, 0])
    varying_set, after_set = set(varying), set(after_norm)
    for k, r in enumerate(runs[0]):
        if r["stream"] == "app":
            s = per_statement[r["statement_id"]]
            s[0] += 1
            s[1] += k in varying_set
            s[2] += k in after_set
    print(f"\napp statements: {len(per_statement)}")
    print(f"  raw message identical in every run:          {sum(1 for s in per_statement.values() if s[1] == 0)}")
    print(f"  identical after normalisation:               {sum(1 for s in per_statement.values() if s[2] == 0)}")

    sessions = collections.defaultdict(lambda: [[] for _ in runs])
    for i, recs in enumerate(runs):
        for r in recs:
            if r["stream"] == "app" and r["session"]["scope"] == "test":
                sessions[r["test"]["unique_id"]][i].append(r["message"])
    raw = sum(1 for v in sessions.values() if len({dumps(x) for x in v}) == 1)
    norm = sum(1 for v in sessions.values() if len({dumps([normalise(m) for m in x]) for x in v}) == 1)
    print(f"\ntest sessions with app logs: {len(sessions)}")
    print(f"  identical message sequence, raw:             {raw}")
    print(f"  identical message sequence, normalised:      {norm}")

    print("\n== differences left after normalisation, by test (letters: variant per run)")
    by_test = collections.defaultdict(list)
    for k in after_norm:
        by_test[test_name(runs[0][k])].append(k)
    for name, positions in sorted(by_test.items()):
        variants = {}
        pattern = ""
        for recs in runs:
            seq = dumps([normalise(recs[k]["message"]) for k in positions])
            pattern += variants.setdefault(seq, chr(ord("A") + len(variants)))
        statements = len({runs[0][k]["statement_id"] for k in positions})
        print(f"  {name}: {len(positions)} records, {statements} statements, runs {pattern}")
        first = positions[0]
        shown = set()
        for recs, letter in zip(runs, pattern):
            if letter not in shown:
                shown.add(letter)
                print(f"      {letter}: {normalise(recs[first]['message'])[:150]}")
    return 0


if __name__ == "__main__":
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(sys.argv[1:]))
