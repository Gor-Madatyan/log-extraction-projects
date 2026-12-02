#!/usr/bin/env python3
"""Convert output of a pre-standard harness into LogPath standard 1.0.0 records.

Usage:
    migrate_legacy.py {pf4j,microcks} IN_DIR OUT_DIR

IN_DIR is a legacy output directory (pf4j: schema 1.0.0 of pf4j-test-extraction; microcks: schema 1.0 of
microcks-test-extraction, with run-info.json). OUT_DIR receives app-logs.jsonl, harness-logs.jsonl and run.json.
The mapping is the one documented in MIGRATION.md. Records are never added or dropped; seq is kept, so a migrated
record can always be traced back to its legacy line. Fields a legacy harness never recorded become null and are
listed in MIGRATION.md as conformance gaps.
"""
import collections
import json
import pathlib
import re
import sys
import uuid

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from validate import statement_id  # noqa: E402  (same algorithm as the validator)

APP_CATEGORIES = {"app", "app_library"}
FIELD_ORDER = [
    "schema_version", "schema_extension", "record_id", "run_id", "project", "process", "seq", "timestamp",
    "stream", "record_type", "origin",
    "level", "logger", "message", "message_template", "message_arguments", "exception", "context",
    "statement_id", "caller", "thread",
    "session", "test", "lifecycle", "ext",
]
COUNT_KEYS = ["tests_found", "tests_successful", "tests_failed", "tests_aborted", "tests_skipped",
              "containers_found", "containers_failed"]


def load(in_dir):
    recs = []
    for name in ("app-logs.jsonl", "harness-logs.jsonl"):
        with open(in_dir / name, encoding="utf-8") as f:
            recs += [json.loads(line) for line in f if line.strip()]
    return recs


def finish(rec):
    rec["stream"] = "app" if rec["origin"]["category"] in APP_CATEGORIES else "harness"
    rec["statement_id"] = statement_id(rec["caller"], rec["message_template"])
    rec["record_id"] = "%s:%d" % (rec["process"]["id"], rec["seq"])
    return {k: rec[k] for k in FIELD_ORDER}


def lifecycle(event, status=None, duration_ms=None, reason=None, details=None):
    return {"event": event, "status": status, "duration_ms": duration_ms, "reason": reason, "details": details or {}}


def counts_from(records):
    c = collections.Counter()
    for r in records:
        c[r["stream"] + "_records"] += 1
        lc = r["lifecycle"]
        if not lc:
            continue
        if lc["event"] == "test_finished":
            c["tests_" + lc["status"].lower()] += 1
        elif lc["event"] == "skipped":
            c["tests_skipped" if r["session"]["scope"] == "test" else "containers_skipped"] += 1
        elif lc["event"] == "plan_finished":
            c["tests_found"] += lc["details"]["tests_found"]
            c["containers_found"] += lc["details"]["containers_found"]
            c["containers_failed"] += lc["details"]["containers_failed"]
    keys = ["app_records", "harness_records"] + COUNT_KEYS
    return {k: c[k] for k in keys}


def processes_from(records):
    procs = collections.OrderedDict()
    for r in sorted(records, key=lambda r: (r["process"]["started_at"], r["seq"])):
        p = procs.setdefault(r["process"]["id"], dict(r["process"], records=0))
        p["records"] = max(p["records"], r["seq"])
    return list(procs.values())


# ---------------------------------------------------------------------------------------------------- pf4j


def pf4j(in_dir):
    legacy = sorted(load(in_dir), key=lambda r: r["seq"])
    run_id = legacy[0]["run_id"]
    process = {"id": run_id, "pid": None, "module": "pf4j", "started_at": legacy[0]["timestamp"]}
    runner_thread = legacy[0]["thread"]["id"]
    phase_map = {"before_all": "before_all", "after_all": "after_all", "before_each": "before_each",
                 "test_body": "test_body", "after_each": "after_each"}
    out = []
    for r in legacy:
        lc = r["lifecycle"]
        t = r["test"]
        scope = {"run": "process", "class": "container", "test": "test"}[r["session"]["scope"]]

        if r["source_type"] == "lifecycle":
            origin = {"category": "harness", "module": None, "artifact": None, "resolution": "harness"}
        else:
            caller_class = (r["caller"] or {}).get("class", "")
            category = {"app": "app", "test": "test", "third_party": "test_library"}.get(r["origin"])
            if r["origin"] == "harness":
                category = "harness" if caller_class.startswith("logpath.capture") else "test_library"
            if r["origin"] == "jvm":
                category = "platform" if r["caller"] else "unknown"
            origin = {"category": category,
                      "module": "pf4j" if category in ("app", "test") else None,
                      "artifact": None,
                      "resolution": "code_source" if r["caller"] else "unresolved"}

        if scope == "process":
            session = {"id": process["id"], "key": "process:pf4j", "scope": "process", "parent_id": None,
                       "class_session_id": None, "phase": None, "attribution": "none"}
            test = None
        else:
            is_test = scope == "test"
            session = {
                "id": t["test_execution_id"] if is_test else t["class_execution_id"],
                "key": t["unique_id"] if is_test else t["class_unique_id"],
                "scope": scope,
                "parent_id": t["class_execution_id"] if is_test else process["id"],
                "class_session_id": t["class_execution_id"],
                "phase": phase_map[t["phase"]],
                "attribution": "test_thread" if r["thread"]["id"] == runner_thread else "concurrent",
            }
            test = {"engine": t["engine"], "class": t["class"], "class_key": t["class_unique_id"],
                    "method": t["method"] if is_test else None, "display_name": t["display_name"]}

        new_lc = None
        if lc:
            event = {"run_started": "process_started", "run_finished": "plan_finished",
                     "class_started": "container_started", "class_finished": "container_finished",
                     "test_skipped": "skipped"}.get(lc["event"], lc["event"])
            details = dict(lc["details"] or {})
            if event == "plan_finished":
                details = {"tests_found": details["tests_found"], "tests_successful": details["tests_succeeded"],
                           "tests_failed": details["tests_failed"], "tests_aborted": details["tests_aborted"],
                           "tests_skipped": details["tests_skipped"], "containers_found": details["containers_found"],
                           "containers_failed": details["classes_failed"]}
            if event == "skipped":
                # the standard puts a skipped node in its own session (README: "skipped")
                kind = details.pop("kind")
                node_key = details.pop("unique_id")
                node_id = str(uuid.uuid5(uuid.NAMESPACE_URL, run_id + node_key))
                if kind == "test":
                    session = {"id": node_id, "key": node_key, "scope": "test", "parent_id": t["class_execution_id"],
                               "class_session_id": t["class_execution_id"], "phase": "before_each",
                               "attribution": "test_thread"}
                    test = {"engine": t["engine"], "class": t["class"], "class_key": t["class_unique_id"],
                            "method": details.pop("method"), "display_name": details.pop("display_name")}
                else:
                    session = {"id": node_id, "key": node_key, "scope": "container", "parent_id": process["id"],
                               "class_session_id": node_id, "phase": "before_all", "attribution": "test_thread"}
                    test = {"engine": "junit-jupiter", "class": details.pop("class"), "class_key": node_key,
                            "method": None, "display_name": details.pop("display_name")}
                details.pop("class", None)
                details.pop("method", None)
                scope = session["scope"]
            new_lc = lifecycle(event, lc["status"], lc["duration_ms"], lc["reason"], details)

        exc = r["exception"]
        rec = {
            "schema_version": "1.0.0", "schema_extension": "pf4j/1.0.0", "run_id": run_id, "project": "pf4j",
            "process": process, "seq": r["seq"], "timestamp": r["timestamp"],
            "record_type": {"slf4j": "log"}.get(r["source_type"], r["source_type"]),
            "origin": origin,
            "level": r["level"],
            "logger": "logpath.lifecycle" if lc else r["logger"],
            "message": r["message"],
            "message_template": r["template"],
            "message_arguments": None if r["template"] is None else (r["params"] or []),
            "exception": None if exc is None else {"class": exc["class"], "message": exc["message"],
                                                   "stack_trace": exc["stack_trace"], "frames_omitted": 0},
            "context": r["mdc"] or {},
            "caller": r["caller"],
            "thread": r["thread"],
            "session": session, "test": test, "lifecycle": new_lc, "ext": {},
        }
        out.append(finish(rec))

    start = next(r for r in legacy if r["lifecycle"] and r["lifecycle"]["event"] == "run_started")
    end = next((r for r in reversed(legacy) if r["lifecycle"] and r["lifecycle"]["event"] == "run_finished"), None)
    d = start["lifecycle"]["details"]
    os_parts = (d.get("os") or "").rsplit(" ", 1)
    manifest = {
        "schema_version": "1.0.0", "schema_extension": "pf4j/1.0.0", "run_id": run_id, "run_label": None,
        "project": "pf4j", "project_version": d.get("project_version"), "git_commit": d.get("git_commit"),
        "harness": {"name": "logpath-capture", "version": None},
        "selection": {"mode": "explicit" if d["selection"].get("mode") == "explicit" else "suite", "scope": "all",
                      "requested": d["selection"].get("requested") or [],
                      "resolved": d["selection"].get("resolved") or []},
        "environment": {"runtime": "java", "runtime_version": d.get("java_version"),
                        "runtime_vendor": d.get("java_vendor"), "os": os_parts[0] or None,
                        "arch": os_parts[1] if len(os_parts) > 1 else None},
        "config": {"log_level": d.get("log_level", "DEBUG"), "capture_console": True, "max_stack_depth": None},
        "started_at": legacy[0]["timestamp"], "finished_at": legacy[-1]["timestamp"],
        "complete": end is not None, "exit_code": None,
    }
    return out, manifest


# ------------------------------------------------------------------------------------------------ microcks


def render_throwable(t, prefix=""):
    lines = ["%s%s%s" % (prefix, t["class"], ": " + t["message"] if t.get("message") is not None else "")]
    lines += ["\tat " + f for f in t.get("stack") or []]
    omitted = t.get("frames_omitted") or 0
    if omitted:
        lines.append("\t... %d more" % omitted)
    if t.get("cause"):
        text, more = render_throwable(t["cause"], "Caused by: ")
        lines.append(text)
        omitted += more
    return "\n".join(lines), omitted


def microcks(in_dir):
    legacy = load(in_dir)
    legacy.sort(key=lambda r: (r["jvm"]["started_at"], r["seq"]))
    info = json.loads((in_dir / "run-info.json").read_text())
    category = {"application": "app", "library": "app_library", "jdk": "platform", "test_class": "test",
                "test_library": "test_library", "harness": "harness"}
    resolution = {"jdk_caller": "platform_caller"}
    phase_map = {"class_setup": "before_all", "class_teardown": "after_all", "before_each": "before_each",
                 "test": "test_body", "after_each": "after_each", "fork": None}
    found = {}
    containers = collections.Counter()
    started_ts = {}
    out = []
    for r in legacy:
        j, s, lc = r["jvm"], r["session"], r["lifecycle"]
        process = {"id": j["fork_id"], "pid": j["pid"], "module": j["module"], "started_at": j["started_at"]}
        if s["type"] == "fork":
            session = {"id": process["id"], "key": "process:%s" % j["module"], "scope": "process", "parent_id": None,
                       "class_session_id": None, "phase": None, "attribution": "none"}
            test = None
        else:
            class_key = re.match(r"^(.*?\[class:[^\]]+\])", s["key"]).group(1)
            session = {"id": s["id"], "key": s["key"], "scope": s["type"],
                       "parent_id": s["parent_id"] or process["id"], "class_session_id": s["class_session_id"],
                       "phase": phase_map[s["phase"]], "attribution": s["attribution"]}
            test = {"engine": re.match(r"^\[engine:([^\]]+)\]", s["key"]).group(1),
                    "class": re.search(r"\[class:([^\]]+)\]", class_key).group(1), "class_key": class_key,
                    "method": s["test_method"], "display_name": s["display_name"]}

        new_lc = None
        if lc:
            event = {"fork_started": "process_started"}.get(lc["event"], lc["event"])
            details = {}
            status, duration = lc["status"], lc["duration_ms"]
            if event == "process_started":
                started_ts[process["id"]] = r["timestamp"]
            elif event == "plan_started":
                details = {"tests_found": lc["tests_found"]}
                found[process["id"]] = lc["tests_found"]
            elif event == "container_started":
                containers[process["id"]] += 1
            elif event == "reporting_entry" and lc.get("reason"):
                details = {"entry": lc["reason"]}
            elif event == "plan_finished":
                c = lc.get("counts") or {}
                details = {"tests_found": found.get(process["id"], 0),
                           "tests_successful": c.get("tests_successful", 0), "tests_failed": c.get("tests_failed", 0),
                           "tests_aborted": c.get("tests_aborted", 0), "tests_skipped": c.get("tests_skipped", 0),
                           "containers_found": containers[process["id"]],
                           "containers_failed": c.get("containers_failed", 0)}
                status = "FAILED" if details["tests_failed"] or details["containers_failed"] else "SUCCESSFUL"
                duration = r["elapsed_ms"]
            new_lc = lifecycle(event, status, duration, lc["reason"] if event == "skipped" else None, details)

        console = r["record_type"] in ("stdout", "stderr")
        template = r["message_template"]
        exc = None
        if r["throwable"]:
            text, omitted = render_throwable(r["throwable"])
            exc = {"class": r["throwable"]["class"], "message": r["throwable"].get("message"),
                   "stack_trace": text, "frames_omitted": omitted}
        o = r["origin"]
        rec = {
            "schema_version": "1.0.0", "schema_extension": "microcks/1.0.0", "run_id": r["run_id"],
            "project": "microcks", "process": process, "seq": r["seq"], "timestamp": r["timestamp"],
            "record_type": r["record_type"],
            "origin": {"category": category[o["category"]], "module": o.get("module"), "artifact": o.get("artifact"),
                       "resolution": resolution.get(o.get("resolution"), o.get("resolution"))},
            "level": None if console else r["level"],
            "logger": None if console else ("logpath.lifecycle" if lc else r["logger"]),
            "message": r["message"],
            "message_template": template,
            "message_arguments": None if template is None else (r["arguments"] or []),
            "exception": exc,
            "context": r["mdc"] or {},
            "caller": r["source"],
            "thread": r["thread"],
            "session": session, "test": test, "lifecycle": new_lc,
            "ext": {"elapsed_ms": r["elapsed_ms"], "trace": r["trace"], "key_values": r["key_values"] or {},
                    "markers": r["markers"] or []},
        }
        out.append(finish(rec))

    selection = info.get("selection", "")
    explicit = not selection.startswith("suite")
    manifest = {
        "schema_version": "1.0.0", "schema_extension": "microcks/1.0.0", "run_id": info["run_id"],
        "run_label": info.get("run_label"), "project": "microcks", "project_version": None, "git_commit": None,
        "harness": {"name": "logextract", "version": None},
        "selection": {"mode": "explicit" if explicit else "suite",
                      "scope": "all" if explicit else selection.split(":", 1)[1],
                      "requested": selection.split(",") if explicit else [], "resolved": []},
        "environment": {"runtime": "java", "runtime_version": None, "runtime_vendor": None, "os": None, "arch": None},
        "config": {"log_level": "DEBUG", "capture_console": True, "max_stack_depth": 64,
                   "docker_mode": info.get("docker_mode"), "modules": info.get("modules"),
                   "phases": info.get("phases")},
        "started_at": info["started_at"], "finished_at": info.get("finished_at"),
        "complete": True, "exit_code": info.get("maven_exit_code"),
    }
    return out, manifest


def main(argv):
    if len(argv) != 3 or argv[0] not in ("pf4j", "microcks"):
        print(__doc__)
        return 2
    kind, in_dir, out_dir = argv[0], pathlib.Path(argv[1]), pathlib.Path(argv[2])
    records, manifest = (pf4j if kind == "pf4j" else microcks)(in_dir)
    records.sort(key=lambda r: (r["process"]["started_at"], r["seq"]))
    manifest["processes"] = processes_from(records)
    manifest["counts"] = counts_from(records)
    manifest["ext"] = {}
    out_dir.mkdir(parents=True, exist_ok=True)
    for stream in ("app", "harness"):
        with open(out_dir / ("%s-logs.jsonl" % stream), "w", encoding="utf-8") as f:
            for r in records:
                if r["stream"] == stream:
                    f.write(json.dumps(r, ensure_ascii=False, separators=(",", ":")) + "\n")
    with open(out_dir / "run.json", "w", encoding="utf-8") as f:
        json.dump(manifest, f, indent=2)
        f.write("\n")
    print("%s -> %s: %d records" % (in_dir, out_dir, len(records)))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
