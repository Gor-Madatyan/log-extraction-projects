#!/usr/bin/env python3
"""
Does a test's log depend on which other test classes ran before it in the same JVM?

Usage:
    python3 isolation.py COMBINED_RUN_DIR ISOLATED_PARENT_DIR [--json report.json] [--examples N]

COMBINED_RUN_DIR is one run of a selection (e.g. runs/run-1); ISOLATED_PARENT_DIR holds one run directory per test
class of the same selection, each class run alone in its own container (one tools/run.sh run per class). Test and container
sessions are aligned by session.key and compared on the application stream: record count, the ordered ext.location_id
and statement_id sequences, and the message sequence after the masks of determinism.py (L0 raw .. L4 numbers). The
whole suite runs every class in one JVM next to ~300 others, so sessions that differ here are the ones whose content
depends on JVM-wide state (static caches, OnceLogger's time window, class initialisation done by an earlier class).
"""
import argparse
import collections
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from determinism import normalize_levels, LEVELS  # noqa: E402


def load(dirs):
    """session.key -> list of (location_id, statement_id, level hashes, markers, message prefix, caller method)."""
    sessions = collections.OrderedDict()
    scopes = {}
    for d in dirs:
        with open(os.path.join(d, "app-logs.jsonl")) as f:
            for line in f:
                r = json.loads(line)
                k = r["session"]["key"]
                scopes[k] = r["session"]["scope"]
                c = r["caller"] or {}
                sessions.setdefault(k, []).append((
                    r["ext"]["location_id"], r["statement_id"], [hash(x) for x in normalize_levels(r["message"])],
                    tuple(r["ext"].get("markers") or ()), r["message"][:200], "%s.%s" % (c.get("class", "?").rsplit(".", 1)[-1],
                                                                              c.get("method"))))
        with open(os.path.join(d, "harness-logs.jsonl")) as f:
            for line in f:
                r = json.loads(line)
                lc = r["lifecycle"]
                if lc and lc["event"] in ("test_started", "container_started"):
                    scopes[r["session"]["key"]] = r["session"]["scope"]
                    sessions.setdefault(r["session"]["key"], [])
    return sessions, scopes


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("combined")
    ap.add_argument("isolated_parent")
    ap.add_argument("--json")
    ap.add_argument("--examples", type=int, default=8)
    a = ap.parse_args()
    iso_dirs = sorted(os.path.join(a.isolated_parent, d) for d in os.listdir(a.isolated_parent)
                      if os.path.isfile(os.path.join(a.isolated_parent, d, "app-logs.jsonl")))
    comb, scopes = load([a.combined])
    iso, scopes_iso = load(iso_dirs)
    scopes.update(scopes_iso)

    report = {"combined": a.combined, "isolated_runs": len(iso_dirs)}
    for scope in ("test", "container"):
        keys = [k for k in comb if scopes.get(k) == scope]
        res = collections.Counter()
        level_ok = collections.Counter()
        diffs = collections.Counter()
        examples = []
        rec_total = rec_in_diff = 0
        for k in keys:
            x, y = comb.get(k, []), iso.get(k)
            if y is None:
                res["missing_in_isolated"] += 1
                continue
            res["sessions"] += 1
            rec_total += len(x)
            if len(x) == len(y):
                res["same_count"] += 1
            if [e[0] for e in x] == [e[0] for e in y]:
                res["same_location_seq"] += 1
            else:
                rec_in_diff += len(x)
                cx = collections.Counter(e[5] for e in x)
                cy = collections.Counter(e[5] for e in y)
                for loc in set(cx) | set(cy):
                    if cx[loc] != cy[loc]:
                        diffs[(loc, "ONCE" if any("ONCE" in e[3] for e in x + y if e[5] == loc) else "")] += 1
                if len(examples) < a.examples:
                    examples.append({"session": k, "combined_records": len(x), "isolated_records": len(y),
                                     "callers_with_different_counts": sorted(
                                         ["%s: %d vs %d" % (loc, cx[loc], cy[loc])
                                          for loc in set(cx) | set(cy) if cx[loc] != cy[loc]])[:6]})
            if [e[1] for e in x] == [e[1] for e in y]:
                res["same_statement_seq"] += 1
            if [e[0] for e in x if "ONCE" not in e[3]] == [e[0] for e in y if "ONCE" not in e[3]]:
                res["same_location_seq_without_once"] += 1
            for li, lv in enumerate(LEVELS):
                if len(x) == len(y) and all(p[2][li] == q[2][li] for p, q in zip(x, y)):
                    level_ok[lv] += 1
        n = res["sessions"]
        pct = lambda v: round(100.0 * v / n, 2) if n else None
        report[scope] = {
            "sessions_compared": n,
            "missing_in_isolated": res["missing_in_isolated"],
            "same_record_count_pct": pct(res["same_count"]),
            "same_location_id_sequence_pct": pct(res["same_location_seq"]),
            "same_statement_id_sequence_pct": pct(res["same_statement_seq"]),
            "same_location_id_sequence_without_once_pct": pct(res["same_location_seq_without_once"]),
            "identical_messages_by_mask_level_pct": {lv: pct(level_ok[lv]) for lv in LEVELS},
            "records_in_differing_sessions_pct": round(100.0 * rec_in_diff / rec_total, 2) if rec_total else None,
            "callers_with_different_counts": [{"caller": c, "marker": m, "sessions": s}
                                              for (c, m), s in diffs.most_common(20)],
            "examples": examples,
        }
    text = json.dumps(report, indent=2)
    if a.json:
        with open(a.json, "w") as f:
            f.write(text)
    print(text)


if __name__ == "__main__":
    sys.exit(main())
