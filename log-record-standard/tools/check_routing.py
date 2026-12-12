#!/usr/bin/env python3
"""Check that records are routed to the right stream (app vs harness) and report how they were classified.

Usage:
    python3 check_routing.py OUTPUT_DIR [--production-prefix PREFIX ...] [--top N]

Complements validate.py, which only checks that each record is in the file its own origin.category
says. This script checks that the classification itself is plausible (see docs/record.md, "Routing"):

  FAIL  app-logs.jsonl record whose caller class name looks like a test class
  FAIL  app-logs.jsonl record with origin.category outside {app, app_library}
  WARN  records with origin.category = unknown or origin.resolution = unresolved
  WARN  top loggers of app-logs.jsonl outside --production-prefix (only when prefixes are given)

Exit 0 when there is no FAIL; warnings need a human decision and are listed for it. Standard library only.
"""
import argparse
import collections
import json
import pathlib
import re
import sys

TEST_CLASS = re.compile(r"(Test|Tests|TestCase|IT)(\$.*)?$")
APP_CATEGORIES = {"app", "app_library"}


def read(path):
    if not path.exists():
        return []
    with path.open(encoding="utf-8") as f:
        return [json.loads(line) for line in f if line.strip()]


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("output_dir", type=pathlib.Path)
    ap.add_argument("--production-prefix", action="append", default=[],
                    help="logger / package prefix of production code or runtime libraries; repeatable")
    ap.add_argument("--top", type=int, default=20, help="number of top loggers to list")
    args = ap.parse_args(argv)

    app = read(args.output_dir / "app-logs.jsonl")
    harness = read(args.output_dir / "harness-logs.jsonl")
    fails, warns = [], []

    print("count  stream  category  resolution")
    dist = collections.Counter(
        (r.get("stream"), r["origin"]["category"], r["origin"]["resolution"]) for r in app + harness)
    for (s, c, res), n in dist.most_common():
        print(f"{n:7d}  {s}  {c}  {res}")

    print(f"\nTop {args.top} loggers of app-logs.jsonl:")
    loggers = collections.Counter(r.get("logger") or "<console>" for r in app)
    for name, n in loggers.most_common(args.top):
        print(f"{n:7d}  {name}")

    bad_cat = collections.Counter(r["origin"]["category"] for r in app if r["origin"]["category"] not in APP_CATEGORIES)
    for c, n in bad_cat.items():
        fails.append(f"{n} records in app-logs.jsonl have origin.category={c}")

    test_callers = collections.Counter(
        r["caller"]["class"] for r in app if (r.get("caller") or {}).get("class") and TEST_CLASS.search(r["caller"]["class"]))
    for cls, n in test_callers.most_common(10):
        fails.append(f"{n} records in app-logs.jsonl have test-class caller {cls}")

    unknown = sum(1 for r in app + harness
                  if r["origin"]["category"] == "unknown" or r["origin"]["resolution"] == "unresolved")
    if unknown:
        warns.append(f"{unknown} records are unknown / unresolved: explain or fix the origin rules")

    if args.production_prefix:
        outside = [(n, c) for c, n in loggers.most_common(args.top)
                   if c != "<console>" and not c.startswith(tuple(args.production_prefix))]
        for n, c in outside:
            warns.append(f"top logger outside production prefixes: {c} ({n} records)")

    print()
    for w in warns:
        print("WARN", w)
    for f in fails:
        print("FAIL", f)
    print("OK" if not fails else "FAILED")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
