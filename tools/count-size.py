#!/usr/bin/env python3

"""Size and log-statement counts of each harness's scope, one rule for every project.

Usage: tools/count-size.py [--json PATH] [project-id ...]   (default: all); needs work/<id>/src (tools/fetch-upstream.sh)
Prints one line per project; with --json PATH also writes all results to PATH as JSON.

Scope = the base directories below (the modules whose tests the harness runs); inside them, every Maven/Gradle
module that has at least one test source file contributes its src/main/{java,kotlin}.
kLOC  = non-blank lines of .java/.kt main sources after removing comments, / 1000
Log statements = regex matches of logger calls (log/logger/LOG.<level>( ...), the rules of
  logging_analysis/analyze2.py (LOG_CALL), counted on comment-stripped sources.
Also reports the same counts for test sources and the number of static test methods.
"""
import json
import os
import re
import sys

COMMENT = re.compile(r'//[^\n]*|/\*.*?\*/', re.DOTALL)
LOG_CALL = re.compile(r'\b(?:log|LOG|logger|LOGGER|Logger|_log|_logger|sLog|sLogger|LOGGER_\w+|log_|[A-Z_]*LOG(?:GER)?|[a-z]\w*Logger|[a-z]\w*Log)\s*\.\s*'
                      r'(trace|debug|info|warn|warning|error|fatal|severe|fine|finer|finest|config|atTrace|atDebug|atInfo|atWarn|atError)\s*\(')
TEST_ANN = re.compile(r'^\s*@(?:org\.junit\.(?:jupiter\.api\.)?)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b', re.MULTILINE)
SKIP = {'.git', 'node_modules', 'target', 'build'}

BASES = {
    'dm-ai': ['dmtools-core'],
    'microcks': ['commons/util', 'commons/model', 'commons/util-el', 'webapp'],
    'openapi-generator': ['modules/openapi-generator'],
    'pf4j': ['pf4j'],
}
ALL = ['dm-ai', 'metastore2', 'microcks', 'openapi-generator', 'pf4j']


def src_files(root, kind):
    for dp, dn, fn in os.walk(root):
        dn[:] = [d for d in dn if d not in SKIP]
        rel = dp.replace(os.sep, '/') + '/'
        if f'/src/{kind}/java/' in rel or f'/src/{kind}/kotlin/' in rel:
            for f in fn:
                if f.endswith(('.java', '.kt')):
                    yield os.path.join(dp, f)


def module_of(path, kind):
    return path.split(f'/src/{kind}/')[0]


def measure(files):
    loc = calls = tests = 0
    for f in files:
        with open(f, encoding='utf-8', errors='replace') as fh:
            raw = fh.read()
        src = COMMENT.sub('', raw)
        loc += sum(1 for l in src.splitlines() if l.strip())
        calls += len(LOG_CALL.findall(src))
        tests += len(TEST_ANN.findall(src))
    return loc, calls, tests


args = sys.argv[1:]
json_path = None
if '--json' in args:
    i = args.index('--json')
    json_path = args[i + 1]
    del args[i:i + 2]

out = {}
for p in (args or ALL):
    root = os.path.join('work', p, 'src')
    main, test = [], []
    for b in BASES.get(p, ['.']):
        base = os.path.join(root, b)
        tmods = {module_of(f, 'test') for f in src_files(base, 'test')}
        test += list(src_files(base, 'test'))
        main += [f for f in src_files(base, 'main') if module_of(f, 'main') in tmods]
    ml, mc, _ = measure(main)
    tl, tc, tn = measure(test)
    out[p] = {'main_kloc': round(ml / 1000, 1), 'main_log_statements': mc, 'test_kloc': round(tl / 1000, 1),
                  'test_log_statements': tc, 'static_test_methods': tn, 'main_files': len(main)}
    print(p, out[p], flush=True)
if json_path:
    with open(json_path, 'w') as fh:
        json.dump(out, fh, indent=1)
    print('wrote', json_path)
