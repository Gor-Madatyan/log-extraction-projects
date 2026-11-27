#!/usr/bin/env python3
"""
Validate JSONL log files against schema/log-record.schema.json and check stream routing.

Usage: python3 validate.py FILE.jsonl [FILE.jsonl ...]      (requires: pip install jsonschema)
"""
import json
import os
import sys

import jsonschema

SCHEMA = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "schema", "log-record.schema.json")
APP_CATEGORIES = {"application", "library", "jdk"}


def main(paths):
    with open(SCHEMA) as f:
        validator = jsonschema.Draft202012Validator(json.load(f))
    bad = 0
    for path in paths:
        expected = "app" if os.path.basename(path).startswith("app") else "harness"
        n = 0
        with open(path) as f:
            for i, line in enumerate(f, 1):
                n += 1
                rec = json.loads(line)
                errors = list(validator.iter_errors(rec))
                stream_ok = rec.get("stream") == expected and \
                    ((rec["origin"]["category"] in APP_CATEGORIES) == (expected == "app"))
                if errors or not stream_ok:
                    bad += 1
                    if bad <= 10:
                        print("%s:%d %s" % (path, i, errors[0].message if errors else "wrong stream/category"))
        print("%s: %d records checked" % (path, n))
    print("invalid records: %d" % bad)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
