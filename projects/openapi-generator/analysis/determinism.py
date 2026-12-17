#!/usr/bin/env python3
"""
Compare several log-extraction runs and measure how deterministic the extracted logs are.

Usage:
    python3 determinism.py RUN_DIR [RUN_DIR ...] [--json report.json] [--examples N]

Each RUN_DIR holds app-logs.jsonl, harness-logs.jsonl and run.json produced by one container execution
(log-record standard 1.0.0). Adapted from the dependency-check harness for openapi-generator: records are
reduced to slim dicts while loading (messages truncated, the five masking levels kept as hashes), because one run of
the representative selection is ~130 MB of JSON; the "without_once_logger" view drops records carrying the SLF4J
marker ONCE (OnceLogger's time-based de-duplication, DETERMINISM.md). Sessions are aligned across runs with the run-independent session key
(session.key, i.e. the JUnit unique id) and compared stream by stream at several levels:

  count     same number of records
  multiset  same multiset of event templates (order ignored)
  template  same ordered sequence of event templates (logger + message_template; console lines: record_type +
            fully masked line)
  keys      same ordered sequence of event keys (statement_id, ext.location_id): what sequence-based anomaly
            detectors consume; no masking needed
  L0..L4    same ordered sequence of messages after progressively masking variable tokens:
            L0 raw, L1 +timestamps, L2 +ids (uuid / object id / hex / hash), L3 +temp paths and
            ports, L4 +every remaining number
"""
import argparse
import collections
import difflib
import json
import os
import re
import statistics
import sys

MASKS = [
    ("timestamps", [
        (re.compile(r"\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z|[+-]\d{2}:?\d{2})?"), "<TS>"),
        (re.compile(r"\b(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun), \d{1,2} \w{3} \d{4} \d{2}:\d{2}:\d{2} \w+"), "<TS>"),
        (re.compile(r"\b\d{2}:\d{2}:\d{2}(?:\.\d+)?\b"), "<TIME>"),
        (re.compile(r"\b1[6-9]\d{11}\b"), "<EPOCHMS>"),
    ]),
    ("ids", [
        (re.compile(r"\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b"), "<UUID>"),
        (re.compile(r"\b[0-9a-f]{24}\b"), "<OID>"),
        (re.compile(r"\b0x[0-9a-fA-F]+\b|\b[0-9a-f]{16,}\b"), "<HEX>"),
        (re.compile(r"@[0-9a-f]{4,8}\b"), "@<HASH>"),
        (re.compile(r"\$\$[A-Za-z]*\$\$\w+|/0x[0-9a-f]+"), "<GEN>"),
    ]),
    ("paths_ports", [
        (re.compile(r"/tmp/[^\s,;\]\)\"']+"), "<TMP>"),
        (re.compile(r"(?<=[:/])(?:localhost|127\.0\.0\.1|host\.docker\.internal|[\w.-]+\.internal)?:\d{2,5}\b"), ":<PORT>"),
        (re.compile(r"\b(?:localhost|127\.0\.0\.1|host\.docker\.internal):\d{2,5}\b"), "<HOST>:<PORT>"),
        (re.compile(r"\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b"), "<IP>"),
    ]),
    ("numbers", [
        (re.compile(r"\d+(?:\.\d+)?"), "<N>"),
    ]),
]
LEVELS = ["L0", "L1", "L2", "L3", "L4"]


def normalize_levels(msg):
    out = [msg]
    cur = msg
    for _, rules in MASKS:
        for rx, rep in rules:
            cur = rx.sub(rep, cur)
        out.append(cur)
    return out  # [L0, L1, L2, L3, L4]


def template_of(r):
    if "_template" in r:
        return r["_template"]
    if r["record_type"] == "lifecycle":
        lc = r.get("lifecycle") or {}
        return "lifecycle:%s:%s" % (lc.get("event"), lc.get("status"))
    if r.get("message_template") is not None:
        # Mask the template too: some libraries log pre-formatted strings (no placeholders) that embed
        # object hashes, ports or PIDs.
        return "%s|%s" % (r["logger"], normalize_levels(r["message_template"])[4])
    # stdout / stderr: no logger and no template, use the channel and the fully masked line.
    return "%s|%s" % (r["logger"] or r["record_type"], normalize_levels(r["message"])[4])


def short(t):
    """Readable, bounded form of a (possibly huge) template string that stays unique."""
    return t if len(t) <= 160 else "%s…#%x" % (t[:160], hash(t) & 0xffffffff)


def slim(r):
    """Keep what the comparison needs; full messages only as hashes of their five masking levels."""
    lc = r.get("lifecycle")
    t = r.get("test")
    return {
        "record_type": r["record_type"], "logger": r["logger"], "level": r["level"],
        "session": {k: r["session"][k] for k in ("id", "key", "scope", "attribution")},
        "test": {"class": t["class"]} if t else None,
        "lifecycle": {"event": lc["event"], "status": lc["status"]} if lc else None,
        "origin": {"category": r["origin"]["category"]},
        "thread": {"name": r["thread"]["name"]},
        "statement_id": r["statement_id"],
        "ext": {"location_id": r["ext"].get("location_id"), "markers": r["ext"].get("markers") or []},
        "message": r["message"][:240],
        "_levels": [hash(x) for x in normalize_levels(r["message"])],
        "_template": short(template_of(r)),
    }


def load_run(path):
    run = {"path": path, "streams": {}, "info": None}
    info_path = os.path.join(path, "run.json")
    if os.path.exists(info_path):
        with open(info_path) as f:
            run["info"] = json.load(f)
    for stream, fname in (("app", "app-logs.jsonl"), ("harness", "harness-logs.jsonl")):
        sessions = collections.OrderedDict()
        records = []
        with open(os.path.join(path, fname)) as f:
            for line in f:
                records.append(slim(json.loads(line)))
        # File order is the emission order (processes run sequentially, seq is monotonic within a process).
        for r in records:
            key = r["session"].get("key") or r["session"]["id"]
            sessions.setdefault(key, []).append(r)
        run["streams"][stream] = {"records": records, "sessions": sessions}
    return run


def pct(a, b):
    return round(100.0 * a / b, 2) if b else None


def summarize_run(run):
    s = {"path": run["path"], "info": run["info"]}
    for stream, data in run["streams"].items():
        recs = data["records"]
        s[stream] = {
            "records": len(recs),
            "sessions": len(data["sessions"]),
            "by_record_type": dict(collections.Counter(r["record_type"] for r in recs)),
            "by_category": dict(collections.Counter(r["origin"]["category"] for r in recs)),
            "by_level": dict(collections.Counter(r["level"] for r in recs)),
            "by_attribution": dict(collections.Counter(r["session"]["attribution"] for r in recs)),
            "distinct_templates": len(set(template_of(r) for r in recs)),
        }
    return s


def test_outcomes(run):
    out = {}
    for r in run["streams"]["harness"]["records"]:
        lc = r.get("lifecycle")
        if r["record_type"] == "lifecycle" and lc and lc["event"] in ("test_finished", "skipped") \
                and r["session"]["scope"] == "test":
            out[r["session"]["key"]] = lc["status"]
    return out


def test_order(run):
    return [r["session"]["key"] for r in run["streams"]["harness"]["records"]
            if r["record_type"] == "lifecycle" and r["lifecycle"]["event"] == "test_started"]


def session_key(r):
    return r["session"].get("key") or r["session"]["id"]


def class_key(r):
    """Group by test class (all tests + class-level records of a class); process scope stays per module."""
    if r["test"]:
        return "class:" + r["test"]["class"]
    return session_key(r)


def regroup(runs, stream, record_filter=None, key_fn=session_key):
    """Re-index sessions of every run with another filter / grouping key."""
    out = []
    for run in runs:
        recs = [r for r in run["streams"][stream]["records"] if record_filter is None or record_filter(r)]
        sessions = collections.OrderedDict()
        for r in recs:
            sessions.setdefault(key_fn(r), []).append(r)
        out.append({"path": run["path"], "info": run["info"],
                    "streams": {stream: {"records": recs, "sessions": sessions}}})
    return out


def compare_stream(runs, stream, examples):
    keys = []
    seen = set()
    for run in runs:
        for k in run["streams"][stream]["sessions"]:
            if k not in seen:
                seen.add(k)
                keys.append(k)
    n = len(runs)
    res = collections.Counter()
    per_session = []
    level_ok = collections.Counter()
    variable_templates = collections.Counter()
    variable_mask_kind = collections.Counter()
    order_only_loggers = collections.Counter()
    similarity = []
    count_cv = []
    ex = {"count": [], "template": [], "order": [], "value": []}
    for k in keys:
        seqs = [run["streams"][stream]["sessions"].get(k) for run in runs]
        present = sum(1 for s in seqs if s is not None)
        seqs = [s or [] for s in seqs]
        res["sessions"] += 1
        if present < n:
            res["missing_in_some_run"] += 1
        counts = [len(s) for s in seqs]
        if len(set(counts)) == 1:
            res["same_count"] += 1
        elif statistics.mean(counts) > 0:
            count_cv.append(statistics.pstdev(counts) / statistics.mean(counts))
        tmpl = [[template_of(r) for r in s] for s in seqs]
        same_multiset = all(collections.Counter(t) == collections.Counter(tmpl[0]) for t in tmpl[1:])
        same_template = all(t == tmpl[0] for t in tmpl[1:])
        if same_multiset:
            res["same_multiset"] += 1
        if same_template:
            res["same_template_seq"] += 1
        norm = [[r["_levels"] for r in s] for s in seqs]
        lv_same = []
        for li in range(5):
            ok = all([m[li] for m in x] == [m[li] for m in norm[0]] for x in norm[1:])
            lv_same.append(ok)
            if ok:
                level_ok[LEVELS[li]] += 1
        fully_same = lv_same[0]
        if fully_same:
            res["identical_raw"] += 1
        if not same_template:
            sm = [difflib.SequenceMatcher(None, tmpl[0], t, autojunk=False).ratio() for t in tmpl[1:]]
            similarity.append(min(sm))
            # Which templates are responsible? Count templates whose per-run counts differ.
            all_t = set().union(*[set(t) for t in tmpl])
            cnts = [collections.Counter(t) for t in tmpl]
            diff_t = [t for t in all_t if len(set(c[t] for c in cnts)) > 1]
            for t in diff_t:
                variable_templates[(stream, t[:160])] += 1
            if same_multiset:
                # order-only difference: which loggers are interleaved differently?
                for t in all_t:
                    pos = [[i for i, x in enumerate(tt) if x == t] for tt in tmpl]
                    if any(p != pos[0] for p in pos[1:]):
                        order_only_loggers[t.split("|")[0]] += 1
                if len(ex["order"]) < examples:
                    ex["order"].append(k)
            elif len(ex["template"]) < examples:
                ex["template"].append({"session": k, "counts": counts, "templates_with_varying_count": [
                    {"template": t[:200], "per_run": [c[t] for c in cnts]} for t in sorted(diff_t)[:6]]})
        elif not fully_same:
            # Same event sequence, different values: find the first masking level that equalises it.
            first = next((li for li in range(5) if lv_same[li]), None)
            kind = MASKS[first - 1][0] if first else "beyond_L4"
            variable_mask_kind[kind] += 1
            if len(ex["value"]) < examples:
                # first differing message pair
                for i in range(len(seqs[0])):
                    vals = [s[i]["message"] for s in seqs]
                    if len(set(s[i]["_levels"][0] for s in seqs)) > 1:
                        ex["value"].append({"session": k, "kind": kind, "logger": seqs[0][i]["logger"],
                                            "run1": vals[0][:240],
                                            "run2": next((v for v in vals[1:] if v != vals[0]), vals[-1])[:240]})
                        break
        per_session.append((k, same_template, fully_same))
    total = res["sessions"]
    out = {
        "sessions": total,
        "sessions_missing_in_some_run": res["missing_in_some_run"],
        "same_record_count_pct": pct(res["same_count"], total),
        "same_template_multiset_pct": pct(res["same_multiset"], total),
        "same_template_sequence_pct": pct(res["same_template_seq"], total),
        "identical_messages_by_mask_level_pct": {lv: pct(level_ok[lv], total) for lv in LEVELS},
        "value_only_variation_by_mask": dict(variable_mask_kind),
        "order_only_variation_sessions": res["same_multiset"] - res["same_template_seq"],
        "order_only_variation_top_loggers": order_only_loggers.most_common(10),
        "structural_variation_sessions": total - res["same_multiset"],
        "min_pairwise_template_similarity_of_varying_sessions": {
            "mean": round(statistics.mean(similarity), 4) if similarity else None,
            "median": round(statistics.median(similarity), 4) if similarity else None,
        },
        "record_count_cv_of_varying_sessions_mean": round(statistics.mean(count_cv), 4) if count_cv else None,
        "top_varying_templates": [{"template": t, "sessions": c} for (s, t), c in variable_templates.most_common(25)],
        "examples": ex,
    }
    # Record-level view: fraction of records belonging to fully deterministic sessions.
    rec_total = sum(len(run["streams"][stream]["records"]) for run in runs)
    det_keys = {k for k, st, fs in per_session if st}
    index = {id(r): k for run in runs for k, recs in run["streams"][stream]["sessions"].items() for r in recs}
    k_of = lambda r: index.get(id(r))
    rec_det = sum(1 for run in runs for r in run["streams"][stream]["records"]
                  if k_of(r) in det_keys)
    out["records_in_template_stable_sessions_pct"] = pct(rec_det, rec_total)
    return out


def record_level(runs, stream):
    """Align records position by position inside sessions whose template sequence is identical in every run,
    then measure which values vary: message tokens (by masking class) and thread names."""
    keys = set().union(*[set(run["streams"][stream]["sessions"]) for run in runs])
    aligned = 0
    raw_same = 0
    resolved_by = collections.Counter()
    thread_same = 0
    examples = {}
    for k in keys:
        seqs = [run["streams"][stream]["sessions"].get(k) for run in runs]
        if any(s is None for s in seqs):
            continue
        tmpl = [[template_of(r) for r in s] for s in seqs]
        if any(t != tmpl[0] for t in tmpl[1:]):
            continue
        for i in range(len(seqs[0])):
            recs = [s[i] for s in seqs]
            aligned += 1
            msgs = [r["message"] for r in recs]  # first 240 chars, for examples only
            if len(set(re.sub(r"-\d+$", "-<N>", r["thread"]["name"]) for r in recs)) == 1:
                thread_same += 1
            if len(set(r["_levels"][0] for r in recs)) == 1:  # full messages identical
                raw_same += 1
                continue
            levels = [r["_levels"] for r in recs]
            first = next((li for li in range(1, 5) if len(set(l[li] for l in levels)) == 1), None)
            kind = MASKS[first - 1][0] if first else "beyond_L4"
            resolved_by[kind] += 1
            examples.setdefault(kind, []).append({"logger": recs[0]["logger"], "a": msgs[0][:200],
                                                  "b": next(m for m in msgs if m != msgs[0])[:200]}) \
                if len(examples.get(kind, [])) < 4 else None
    return {
        "aligned_records": aligned,
        "identical_message_pct": pct(raw_same, aligned),
        "varying_message_resolved_by_mask": dict(resolved_by),
        "same_thread_pool_pct": pct(thread_same, aligned),
        "examples": examples,
    }


def compare_global_templates(runs, stream):
    per_run = [collections.Counter(template_of(r) for r in run["streams"][stream]["records"]) for run in runs]
    all_t = set().union(*per_run)
    in_all = [t for t in all_t if all(c[t] > 0 for c in per_run)]
    same_freq = [t for t in in_all if len(set(c[t] for c in per_run)) == 1]
    only_some = sorted(((t, [c[t] for c in per_run]) for t in all_t if t not in in_all), key=lambda x: -sum(x[1]))
    return {
        "distinct_templates": len(all_t),
        "templates_in_all_runs": len(in_all),
        "templates_with_identical_frequency": len(same_freq),
        "templates_only_in_some_runs": [{"template": t[:200], "per_run": c} for t, c in only_some[:20]],
    }


def key_sequences(runs, stream):
    """Per session, compare the ordered statement_id / ext.location_id sequences (records with a caller only),
    for all records, test-thread records only, and without the JVM Finalizer thread."""
    filters = {
        "all": lambda r: True,
        "test_thread_only": lambda r: r["session"]["attribution"] != "concurrent",
        "without_once_logger": lambda r: "ONCE" not in r["ext"]["markers"],
    }
    out = {}
    for fname, flt in filters.items():
        res = {}
        for key in ("statement_id", "location_id"):
            get = (lambda r: r["statement_id"]) if key == "statement_id" else (lambda r: r["ext"].get("location_id"))
            per_run = []
            for run in runs:
                d = collections.OrderedDict()
                for r in run["streams"][stream]["records"]:
                    if get(r) is not None and flt(r):
                        d.setdefault(session_key(r), []).append(get(r))
                per_run.append(d)
            keys = set().union(*[set(d) for d in per_run])
            same = [k for k in keys if all(d.get(k) == per_run[0].get(k) for d in per_run[1:])]
            test_keys = [k for k in keys if "[method:" in k or "[test-template" in k or "[dynamic-test" in k]
            same_test = [k for k in test_keys if k in set(same)]
            res[key] = {"sessions": len(keys), "identical_pct": pct(len(same), len(keys)),
                        "test_sessions": len(test_keys), "test_sessions_identical_pct": pct(len(same_test), len(test_keys)),
                        "distinct_keys": len(set(x for d in per_run for v in d.values() for x in v))}
        out[fname] = res
    return out


def per_test_metrics(runs, outcomes):
    """Per-test metrics (PROCEDURE step 8.3). Unit: one test method, aligned across runs on session.key.
    executed: tests with a test_finished result in run 1 (skipped tests did not execute).
    with_logs: executed tests with >= 1 app record attributed to their session in every run.
    deterministic_raw: with_logs tests whose app messages, unmasked (L0), form the same sequence in every run.
    deterministic_template: the same with the template sequence (template_of) instead of the messages."""
    first = runs[0]
    executed = [r["session"]["key"] for r in first["streams"]["harness"]["records"]
                if r["record_type"] == "lifecycle" and r["lifecycle"]["event"] == "test_finished"
                and r["session"]["scope"] == "test"]
    with_logs, raw, tmpl, logs_some_runs, varying = [], [], [], [], []
    for k in executed:
        seqs = [run["streams"]["app"]["sessions"].get(k) or [] for run in runs]
        if not all(seqs):
            if any(seqs):
                logs_some_runs.append({"test": k, "records_per_run": [len(s) for s in seqs]})
            continue
        with_logs.append(k)
        same_raw = all([r["_levels"][0] for r in s] == [r["_levels"][0] for r in seqs[0]] for s in seqs[1:])
        same_tmpl = all([template_of(r) for r in s] == [template_of(r) for r in seqs[0]] for s in seqs[1:])
        if same_raw:
            raw.append(k)
        if same_tmpl:
            tmpl.append(k)
        if not (same_raw and same_tmpl):
            varying.append({"test": k, "raw_equal": same_raw, "template_equal": same_tmpl,
                            "records_per_run": [len(s) for s in seqs]})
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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("runs", nargs="+")
    ap.add_argument("--json", default=None)
    ap.add_argument("--examples", type=int, default=5)
    a = ap.parse_args()
    runs = [load_run(p) for p in a.runs]
    report = {"runs": [summarize_run(r) for r in runs]}

    outcomes = [test_outcomes(r) for r in runs]
    keys = set().union(*[set(o) for o in outcomes])
    flaky = {k: [o.get(k) for o in outcomes] for k in sorted(keys) if len(set(o.get(k) for o in outcomes)) > 1}
    status_per_run = [dict(collections.Counter(o.values())) for o in outcomes]
    orders = [test_order(r) for r in runs]
    report["tests"] = {
        "tests_seen": len(keys),
        "status_per_run": status_per_run,
        "tests_with_varying_outcome": flaky,
        "always_failing": sorted(k for k in keys if all(o.get(k) == "FAILED" for o in outcomes)),
        "execution_order_identical": all(o == orders[0] for o in orders[1:]),
    }
    report["per_test"] = per_test_metrics(runs, outcomes)
    for stream in ("app", "harness"):
        report[stream] = compare_stream(runs, stream, a.examples)
        report[stream]["global_templates"] = compare_global_templates(runs, stream)
        report[stream]["record_level"] = record_level(runs, stream)
        report[stream]["event_keys"] = key_sequences(runs, stream)
        # Alternative views isolating sources of variation.
        views = {
            "test_thread_only": regroup(runs, stream, lambda r: r["session"]["attribution"] != "concurrent"),
            "by_test_class": regroup(runs, stream, None, class_key),
            "by_test_class_test_thread_only": regroup(runs, stream, lambda r: r["session"]["attribution"] != "concurrent", class_key),
            "without_once_logger": regroup(runs, stream, lambda r: "ONCE" not in r["ext"]["markers"]),
        }
        report[stream]["views"] = {}
        for name, rr in views.items():
            v = compare_stream(rr, stream, 0)
            report[stream]["views"][name] = {k: v[k] for k in (
                "sessions", "same_record_count_pct", "same_template_multiset_pct", "same_template_sequence_pct",
                "identical_messages_by_mask_level_pct", "records_in_template_stable_sessions_pct")}

    text = json.dumps(report, indent=2, default=str)
    if a.json:
        with open(a.json, "w") as f:
            f.write(text)
    print(text)


if __name__ == "__main__":
    sys.exit(main())
