#!/usr/bin/env python3
"""Compare the logs of several runs of the same test selection, to see how deterministic they are.

Usage: compare_runs.py [--json FILE] <run dir> <run dir> [<run dir> ...]

Each run dir holds app-logs.jsonl and harness-logs.jsonl in standard 1.0.0 format (one process per pf4j
run, so seq is a total order). Records are aligned by seq; tests are matched by session.key. The report covers:

1. structure: same tests in the same order, and the same log statements (statement_id, level, phase) at
   every position;
2. which fields differ between runs, before and after replacing known random values (temp directories,
   UUIDs) with placeholders;
3. the remaining differences, grouped by test and statement, with the variant each run produced;
4. the per-test metrics of the determinism study (procedure/determinism-study.md, 8.3), also written as the
   "per_test" section of FILE with --json.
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

# fields that are meant to differ per run (random ids, wall-clock time)
PER_RUN_FIELDS = {"record_id", "run_id", "process", "timestamp", "session (ids)"}
CONTENT_FIELDS = ["stream", "record_type", "origin", "level", "logger", "message", "message_template",
                  "message_arguments", "statement_id", "caller", "thread", "exception", "context",
                  "session (key, scope, phase, attribution)", "test"]
SESSION_STABLE = ("key", "scope", "phase", "attribution")
SESSION_IDS = ("id", "parent_id", "class_session_id")


def normalise(text):
    return UUID.sub("<UUID>", TEMP_DIR.sub("<TMP>", text))


def load(run_dir):
    records = []
    for name in ("app-logs.jsonl", "harness-logs.jsonl"):
        with open(pathlib.Path(run_dir) / name, encoding="utf-8") as f:
            records += [json.loads(line) for line in f if line.strip()]
    return sorted(records, key=lambda r: (r["process"]["started_at"], r["seq"]))


def test_name(record):
    t = record["test"]
    if not t:
        return "<process>"
    return t["class"].rsplit(".", 1)[-1] + ("#" + t["method"] if t["method"] else "")


def structure_key(r):
    s = r["session"]
    return (r["stream"], r["origin"]["category"], r["record_type"], r["level"], r["statement_id"],
            s["key"], s["scope"], s["phase"],
            r["lifecycle"] and r["lifecycle"]["event"], r["lifecycle"] and r["lifecycle"]["status"])


def field(r, name):
    if name == "lifecycle.duration_ms":
        return r["lifecycle"] and r["lifecycle"]["duration_ms"]
    if name == "lifecycle (other)":
        return r["lifecycle"] and {k: v for k, v in r["lifecycle"].items() if k != "duration_ms"}
    if name.startswith("session (key"):
        return {k: r["session"][k] for k in SESSION_STABLE}
    if name == "session (ids)":
        return {k: r["session"][k] for k in SESSION_IDS}
    return r[name]


def dumps(value):
    return json.dumps(value, sort_keys=True)


def pct(a, b):
    return round(100.0 * a / b, 2) if b else None


def template(r):
    """Event key of a record: its statement_id; the logger (or channel) and template when there is none."""
    return r["statement_id"] or "%s|%s" % (r["logger"] or r["record_type"], r["message_template"])


def per_test_metrics(runs):
    """Per-test metrics (determinism study 8.3). Unit: one test method, aligned across runs on session.key.
    executed: tests with a test_finished result in run 1 (skipped tests did not execute).
    with_logs: executed tests with >= 1 app record attributed to their session in every run.
    deterministic_raw: with_logs tests whose app messages, unmasked, form the same sequence in every run.
    deterministic_template: the same with the statement_id sequence (template()) instead of the messages."""
    executed = [r["session"]["key"] for r in runs[0]
                if r["stream"] == "harness" and r["record_type"] == "lifecycle"
                and r["lifecycle"]["event"] == "test_finished" and r["session"]["scope"] == "test"]
    by_run = []
    for recs in runs:
        d = collections.defaultdict(list)
        for r in recs:
            if r["stream"] == "app":
                d[r["session"]["key"]].append(r)
        by_run.append(d)
    with_logs, raw, tmpl, logs_some_runs, varying = [], [], [], [], []
    for k in executed:
        seqs = [d.get(k) or [] for d in by_run]
        if not all(seqs):
            if any(seqs):
                logs_some_runs.append({"test": k, "records_per_run": [len(x) for x in seqs]})
            continue
        with_logs.append(k)
        same_raw = all([r["message"] for r in x] == [r["message"] for r in seqs[0]] for x in seqs[1:])
        same_tmpl = all([template(r) for r in x] == [template(r) for r in seqs[0]] for x in seqs[1:])
        raw += [k] if same_raw else []
        tmpl += [k] if same_tmpl else []
        if not (same_raw and same_tmpl):
            varying.append({"test": k, "raw_equal": same_raw, "template_equal": same_tmpl,
                            "records_per_run": [len(x) for x in seqs]})
    n_exec, n_logs = len(executed), len(with_logs)
    return {
        "runs_compared": len(runs),
        "tests_executed": n_exec,
        "tests_with_logs": {"count": n_logs, "pct_of_executed": pct(n_logs, n_exec)},
        "deterministic_raw": {"count": len(raw), "pct_of_executed": pct(len(raw), n_exec),
                              "pct_of_with_logs": pct(len(raw), n_logs)},
        "deterministic_template": {"count": len(tmpl), "pct_of_executed": pct(len(tmpl), n_exec),
                                   "pct_of_with_logs": pct(len(tmpl), n_logs)},
        "tests_with_logs_in_some_runs_only": logs_some_runs,
        "tests_not_deterministic": varying,
    }


def main(dirs, json_out=None):
    runs = [load(d) for d in dirs]
    n = len(runs)
    print(f"runs: {n}")
    for d, recs in zip(dirs, runs):
        app = sum(1 for r in recs if r["stream"] == "app")
        print(f"  {d}: {app} app + {len(recs) - app} harness records")

    per_test = per_test_metrics(runs)
    print("\n== per test (determinism study 8.3)")
    lists = ("tests_with_logs_in_some_runs_only", "tests_not_deterministic")
    print(json.dumps({k: v for k, v in per_test.items() if k not in lists}, indent=2))
    for k in lists:
        print(f"{k}: {len(per_test[k])} (listed in the --json report)")
    if json_out:
        with open(json_out, "w") as f:
            json.dump({"runs": dirs, "per_test": per_test}, f, indent=2)

    if len({len(r) for r in runs}) > 1:
        print("\nrecord counts differ: runs cannot be aligned by seq")
        return 1
    size = len(runs[0])

    print("\n== structure")
    starts = [[r["session"]["key"] for r in recs if r["lifecycle"] and r["lifecycle"]["event"] == "test_started"]
              for recs in runs]
    print(f"same tests in same order:              {all(s == starts[0] for s in starts)}")
    same = [k for k in range(size) if len({structure_key(recs[k]) for recs in runs}) == 1]
    print(f"positions with same statement/context: {len(same)} / {size}")

    print("\n== fields that differ at the same position (records affected)")
    for name in CONTENT_FIELDS + ["lifecycle.duration_ms", "lifecycle (other)"] + sorted(PER_RUN_FIELDS):
        diff = sum(1 for k in range(size) if len({dumps(field(recs[k], name)) for recs in runs}) > 1)
        print(f"  {name:42} {diff}")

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
                sessions[r["session"]["key"]][i].append(r["message"])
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
    args = sys.argv[1:]
    json_out = None
    if args[:1] == ["--json"] and len(args) > 1:
        json_out, args = args[1], args[2:]
    if len(args) < 2:
        print(__doc__)
        sys.exit(2)
    sys.exit(main(args, json_out))
