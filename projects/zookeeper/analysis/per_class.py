#!/usr/bin/env python3
"""Per-class comparison of the application event-key sequences of two runs (zookeeper harness).

For every test session (session.scope == "test") of app-logs.jsonl, aligned on session.key, compares the sequence of
ext.location_id in emission order ((process.started_at, seq)) between run A and run B and classifies it:

  equal       same sequence
  order-only  same multiset of location ids, other order
  structural  records appear or disappear

and, separately, whether the sequence restricted to session.attribution == "test_thread" is equal. Prints one row
per test class (simple name; class templates included) and the loggers whose record counts differ most in the
structural sessions.

    python3 projects/zookeeper/analysis/per_class.py data/zookeeper/output/sample data/zookeeper/output/sample-2
"""
import collections
import json
import re
import sys

CLASS_RE = re.compile(r"\[class(?:-template)?:([^\]]+)\]")


def load(run_dir):
    sessions = collections.defaultdict(list)
    with open(f"{run_dir}/app-logs.jsonl") as f:
        for line in f:
            r = json.loads(line)
            s = r["session"]
            if s["scope"] != "test":
                continue
            sessions[s["key"]].append(
                (r["process"]["started_at"], r["seq"], r["ext"]["location_id"], s["attribution"], r["logger"]))
    for recs in sessions.values():
        recs.sort()
    return sessions


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    a, b = load(sys.argv[1]), load(sys.argv[2])
    rows = collections.defaultdict(collections.Counter)
    struct_loggers = collections.Counter()
    for key in sorted(set(a) | set(b)):
        cls = CLASS_RE.search(key).group(1).rsplit(".", 1)[-1]
        ra, rb = a.get(key, []), b.get(key, [])
        row = rows[cls]
        row["sessions"] += 1
        row["records_a"] += len(ra)
        row["records_b"] += len(rb)
        row["concurrent_a"] += sum(1 for x in ra if x[3] != "test_thread")
        la, lb = [x[2] for x in ra], [x[2] for x in rb]
        if la == lb:
            row["equal"] += 1
        elif collections.Counter(la) == collections.Counter(lb):
            row["order_only"] += 1
        else:
            row["structural"] += 1
            ca, cb = collections.Counter(x[4] for x in ra), collections.Counter(x[4] for x in rb)
            for lg in set(ca) | set(cb):
                struct_loggers[lg] += abs(ca[lg] - cb[lg])
        if [x[2] for x in ra if x[3] == "test_thread"] == [x[2] for x in rb if x[3] == "test_thread"]:
            row["test_thread_equal"] += 1

    print(f"{'class':34} {'sessions':>8} {'equal':>5} {'order':>5} {'struct':>6} {'tt_equal':>8} "
          f"{'records_a':>9} {'records_b':>9} {'concurrent%':>11}")
    total = collections.Counter()
    for cls, row in sorted(rows.items()):
        total.update(row)
        print(f"{cls:34} {row['sessions']:8} {row['equal']:5} {row['order_only']:5} {row['structural']:6} "
              f"{row['test_thread_equal']:8} {row['records_a']:9} {row['records_b']:9} "
              f"{100 * row['concurrent_a'] / max(1, row['records_a']):11.1f}")
    print(f"{'TOTAL':34} {total['sessions']:8} {total['equal']:5} {total['order_only']:5} {total['structural']:6} "
          f"{total['test_thread_equal']:8} {total['records_a']:9} {total['records_b']:9} "
          f"{100 * total['concurrent_a'] / max(1, total['records_a']):11.1f}")
    print("\nloggers with differing counts in structural sessions (sum of |A - B|):")
    for lg, n in struct_loggers.most_common(15):
        print(f"  {n:6}  {lg}")


if __name__ == "__main__":
    main()
