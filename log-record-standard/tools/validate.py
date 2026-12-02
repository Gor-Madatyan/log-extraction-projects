#!/usr/bin/env python3
"""Check a LogPath output directory against the base standard, the project's extension and the run invariants.

Usage:
    validate.py OUTPUT_DIR [--extension EXT.schema.json] [--max-examples N]

OUTPUT_DIR holds app-logs.jsonl, harness-logs.jsonl and run.json. Without --extension the validator looks for
extensions/<project>.schema.json next to this tool's parent directory, then falls back to the base schema.
Schema checks need `pip install jsonschema` (>= 4.18); the invariant checks run without it.
Exit code: 0 when every check passes, 1 otherwise.
"""
import argparse
import collections
import hashlib
import json
import pathlib
import sys

STANDARD_DIR = pathlib.Path(__file__).resolve().parent.parent
BASE = STANDARD_DIR / "schema" / "log-record.base.schema.json"
MANIFEST = STANDARD_DIR / "schema" / "run-manifest.schema.json"
APP_CATEGORIES = {"app", "app_library"}
FINISH_EVENTS = {"container_finished", "test_finished"}


def statement_id(caller, template):
    """The standard statement_id algorithm (README.md, 'statement_id')."""
    if caller is None:
        return None
    key = "%s#%s:%s|%s" % (
        caller["class"],
        caller.get("method") or "",
        "" if caller.get("line") is None else caller["line"],
        template or "",
    )
    return hashlib.sha1(key.encode("utf-8")).hexdigest()[:16]


class Report:
    def __init__(self, max_examples):
        self.max_examples = max_examples
        self.errors = collections.OrderedDict()
        self.warnings = collections.OrderedDict()

    def error(self, check, msg):
        self.errors.setdefault(check, []).append(msg)

    def warn(self, check, msg):
        self.warnings.setdefault(check, []).append(msg)

    def print(self):
        for title, bucket in (("ERROR", self.errors), ("WARNING", self.warnings)):
            for check, msgs in bucket.items():
                print("%s %-22s %d" % (title, check, len(msgs)))
                for m in msgs[: self.max_examples]:
                    print("    " + m)


def load_jsonl(path):
    with open(path, encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def schema_validators(ext_path):
    try:
        import jsonschema
        from referencing import Registry, Resource
    except ImportError:
        print("jsonschema / referencing not installed: skipping schema checks")
        return None, None
    base = json.loads(BASE.read_text())
    manifest = json.loads(MANIFEST.read_text())
    registry = Registry().with_resources([(base["$id"], Resource.from_contents(base)),
                                          (manifest["$id"], Resource.from_contents(manifest))])
    record_schema = json.loads(ext_path.read_text()) if ext_path else base
    fc = jsonschema.Draft202012Validator.FORMAT_CHECKER
    return (jsonschema.Draft202012Validator(record_schema, registry=registry, format_checker=fc),
            jsonschema.Draft202012Validator(manifest, registry=registry, format_checker=fc))


def check(out_dir, ext_path, report):
    files = {s: load_jsonl(out_dir / ("%s-logs.jsonl" % s)) for s in ("app", "harness")}
    manifest_path = out_dir / "run.json"
    manifest = json.loads(manifest_path.read_text()) if manifest_path.exists() else None
    records = files["app"] + files["harness"]
    if not records:
        report.error("files", "no records")
        return files, manifest

    if ext_path is None:
        candidate = STANDARD_DIR / "extensions" / ("%s.schema.json" % records[0].get("project"))
        ext_path = candidate if candidate.exists() else None
    print("record schema: %s" % (ext_path or BASE))

    # --- schema -------------------------------------------------------------------------------------------
    rec_v, man_v = schema_validators(ext_path)
    if rec_v:
        for stream, recs in files.items():
            for r in recs:
                for e in rec_v.iter_errors(r):
                    path = "/".join(str(p) for p in e.absolute_path)
                    report.error("schema", "%s %s: /%s %s" % (stream, r.get("record_id"), path, e.message[:160]))
        if manifest is None:
            report.error("manifest", "run.json missing")
        else:
            for e in man_v.iter_errors(manifest):
                report.error("manifest", "run.json /%s %s" % ("/".join(map(str, e.absolute_path)), e.message[:160]))

    # --- file routing ---------------------------------------------------------------------------------------
    for stream, recs in files.items():
        for r in recs:
            if r.get("stream") != stream:
                report.error("routing", "%s: stream=%s found in %s file" % (r.get("record_id"), r.get("stream"), stream))
            elif (r["origin"]["category"] in APP_CATEGORIES) != (stream == "app"):
                report.error("routing", "%s: category %s in %s file" % (r["record_id"], r["origin"]["category"], stream))

    # --- run identity -------------------------------------------------------------------------------------
    for field in ("run_id", "project", "schema_extension"):
        values = {r.get(field) for r in records}
        if manifest is not None:
            values.add(manifest.get(field))
        if len(values) != 1:
            report.error("run_identity", "%s has %d values: %s" % (field, len(values), sorted(map(str, values))[:5]))

    # --- processes, seq, record_id -----------------------------------------------------------------------------
    by_process = collections.defaultdict(list)
    process_info = {}
    for r in records:
        p = r["process"]
        by_process[p["id"]].append(r)
        if process_info.setdefault(p["id"], p) != p:
            report.error("process", "%s: process fields differ within process %s" % (r["record_id"], p["id"]))
        if r["record_id"] != "%s:%s" % (p["id"], r["seq"]):
            report.error("record_id", "%s: expected %s:%s" % (r["record_id"], p["id"], r["seq"]))
    for pid, recs in by_process.items():
        recs.sort(key=lambda r: r["seq"])
        seqs = [r["seq"] for r in recs]
        if seqs != list(range(1, len(seqs) + 1)):
            report.error("seq", "process %s: seq not 1..%d without gaps or repeats" % (pid, len(seqs)))
        events = [(r["lifecycle"] or {}).get("event") for r in recs]
        if events[0] != "process_started":
            report.error("process_bracketing", "process %s: first record is %s, not process_started" % (pid, events[0]))
        finished = [i for i, e in enumerate(events) if e == "plan_finished"]
        if len(finished) != 1:
            report.error("process_bracketing", "process %s: %d plan_finished events" % (pid, len(finished)))
        else:
            for r in recs[finished[0] + 1:]:
                if r["session"]["scope"] != "process":
                    report.error("process_bracketing", "%s: %s-scope record after plan_finished" % (r["record_id"], r["session"]["scope"]))
        stamps = [r["timestamp"] for r in recs]
        regressions = sum(1 for a, b in zip(stamps, stamps[1:]) if b < a)
        if regressions:
            report.warn("timestamp_order", "process %s: timestamp goes back %d times in seq order" % (pid, regressions))
    starts = sorted(p["started_at"] for p in process_info.values())
    if len(set(starts)) != len(starts):
        report.error("process", "two processes share started_at; (started_at, seq) is not a total order")

    # --- sessions ---------------------------------------------------------------------------------------
    sessions = {}
    for r in records:
        s, t, pid = r["session"], r["test"], r["process"]["id"]
        shape = (s["key"], s["scope"], s["parent_id"], s["class_session_id"], pid,
                 None if t is None else (t["class"], t["class_key"], t["method"]))
        if sessions.setdefault(s["id"], shape) != shape:
            report.error("session_identity", "%s: session %s changes key/scope/parent/test" % (r["record_id"], s["id"]))
        if s["scope"] == "process":
            expected_key = "process:%s" % (r["process"]["module"] or r["project"])
            if s["id"] != pid or s["key"] != expected_key:
                report.error("session_identity", "%s: process session must be id=%s key=%s" % (r["record_id"], pid, expected_key))
        elif t is not None and s["scope"] == "container" and s["id"] == s["class_session_id"] and t["class_key"] != s["key"]:
            report.error("session_identity", "%s: test.class_key differs from the class session key" % r["record_id"])
    for sid, (key, scope, parent, cls, pid, _) in sessions.items():
        if scope == "process":
            continue
        if parent not in sessions:
            report.error("session_tree", "session %s: parent %s never appears" % (sid, parent))
        if cls not in sessions or sessions[cls][1] != "container" or sessions[cls][2] != pid:
            report.error("session_tree", "session %s: class_session_id %s is not a top-level container" % (sid, cls))

    # --- lifecycle bracketing ------------------------------------------------------------------------------
    life = collections.defaultdict(list)
    phases_seen = collections.defaultdict(set)
    for r in sorted(records, key=lambda r: (r["process"]["started_at"], r["seq"])):
        sid = r["session"]["id"]
        if r["session"]["phase"]:
            phases_seen[sid].add(r["session"]["phase"])
        if r["lifecycle"]:
            lc = r["lifecycle"]
            life[sid].append(lc["event"] if lc["event"] != "phase_started" else "phase_started:%s" % lc["details"].get("phase"))
            if lc["event"] in ("container_started", "container_finished") and r["session"]["scope"] != "container":
                report.error("lifecycle_scope", "%s: %s in %s session" % (r["record_id"], lc["event"], r["session"]["scope"]))
            if lc["event"] in ("test_started", "test_finished", "phase_started") and r["session"]["scope"] != "test":
                report.error("lifecycle_scope", "%s: %s in %s session" % (r["record_id"], lc["event"], r["session"]["scope"]))
            if lc["event"] in ("process_started", "plan_started", "plan_finished") and r["session"]["scope"] != "process":
                report.error("lifecycle_scope", "%s: %s in %s session" % (r["record_id"], lc["event"], r["session"]["scope"]))
    for sid, (key, scope, *_rest) in sessions.items():
        if scope == "process":
            continue
        ev = life.get(sid, [])
        kind = "container" if scope == "container" else "test"
        if ev == ["skipped"]:
            continue
        if not ev or ev[0] != kind + "_started" or ev.count(kind + "_finished") != 1:
            report.error("session_bracketing", "%s session %s (%s): events %s" % (kind, sid, key, ev[:6]))
        if kind == "test":
            for phase in ("test_body", "after_each"):
                if phase in phases_seen[sid] and "phase_started:" + phase not in ev:
                    report.error("phase_events", "test session %s (%s): records in %s but no phase_started" % (sid, key, phase))

    # --- statement_id -------------------------------------------------------------------------------------
    for r in records:
        expected = statement_id(r["caller"], r["message_template"])
        if r["statement_id"] != expected:
            report.error("statement_id", "%s: %s, expected %s" % (r["record_id"], r["statement_id"], expected))

    # --- manifest consistency ---------------------------------------------------------------------------------
    if manifest is not None:
        c = manifest.get("counts", {})
        if c.get("app_records") != len(files["app"]) or c.get("harness_records") != len(files["harness"]):
            report.error("manifest", "record counts %s/%s, files have %d/%d" % (
                c.get("app_records"), c.get("harness_records"), len(files["app"]), len(files["harness"])))
        listed = {p["id"]: p for p in manifest.get("processes", [])}
        if set(listed) != set(by_process):
            report.error("manifest", "processes listed %d, found in records %d" % (len(listed), len(by_process)))
        for pid, recs in by_process.items():
            if pid in listed and listed[pid].get("records") != len(recs):
                report.error("manifest", "process %s: records %s, found %d" % (pid, listed[pid].get("records"), len(recs)))
        finished = collections.Counter()
        for r in records:
            lc = r["lifecycle"]
            if lc and lc["event"] == "test_finished":
                finished["tests_" + lc["status"].lower()] += 1
            elif lc and lc["event"] == "skipped" and r["session"]["scope"] == "test":
                finished["tests_skipped"] += 1
        for k in ("tests_successful", "tests_failed", "tests_aborted", "tests_skipped"):
            if c.get(k) != finished[k]:
                report.error("manifest", "counts.%s = %s, lifecycle records give %d" % (k, c.get(k), finished[k]))
    return files, manifest


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("output_dir", type=pathlib.Path)
    ap.add_argument("--extension", type=pathlib.Path)
    ap.add_argument("--max-examples", type=int, default=5)
    args = ap.parse_args(argv)
    report = Report(args.max_examples)
    files, manifest = check(args.output_dir, args.extension, report)
    records = files["app"] + files["harness"]
    print("app records:     %d" % len(files["app"]))
    print("harness records: %d" % len(files["harness"]))
    print("processes:       %d" % len({r["process"]["id"] for r in records}))
    print("sessions:        %s" % dict(collections.Counter(r["session"]["scope"] for r in records)))
    print("app statements:  %d" % len({r["statement_id"] for r in files["app"]}))
    report.print()
    if report.errors:
        print("FAILED: %d check(s) with errors" % len(report.errors))
        return 1
    print("OK: schema and invariants hold")
    return 0


if __name__ == "__main__":
    sys.exit(main())
