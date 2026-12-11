#!/usr/bin/env python3
"""
Validate an output directory against the log-record standard 1.0.0 and the microcks extension.

Usage: python3 validate.py OUTPUT_DIR [--max-examples N]          (requires: pip install jsonschema)

Runs the standard's validator (log-record-standard/tools/validate.py) with
--extension projects/microcks/schema/log-record.schema.json. It checks every record against the schemas, run.json against
the manifest schema, and every invariant of the standard (routing, seq, sessions, lifecycle bracketing, phase_started
events, statement_id, run.json counts). The standard is looked up in $LOG_RECORD_STANDARD, then at the root of this repository
(found by searching the parent folders).
"""
import os
import pathlib
import subprocess
import sys

HERE = pathlib.Path(__file__).resolve().parent
EXTENSION = HERE.parent / "schema" / "log-record.schema.json"


def find_standard():
    candidates = [os.environ.get("LOG_RECORD_STANDARD")] + [str(p / "log-record-standard") for p in HERE.parents]
    for c in candidates:
        if c and (pathlib.Path(c) / "tools" / "validate.py").is_file():
            return pathlib.Path(c)
    return None


def main(argv):
    if not argv or argv[0].startswith("-"):
        print(__doc__)
        return 2
    std = find_standard()
    if std is None:
        print("log-record-standard not found: set LOG_RECORD_STANDARD to its directory")
        return 2
    cmd = [sys.executable, str(std / "tools" / "validate.py"), argv[0], "--extension", str(EXTENSION)] + argv[1:]
    return subprocess.call(cmd)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
