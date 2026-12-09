#!/usr/bin/env python3

"""Size and log-statement metrics of each project, per Maven/Gradle module and globally.

Usage: tools/count-size.py [--json PATH] [project-id ...]   (default: every work/<id>/src); needs tools/fetch-upstream.sh
Prints one table per project; with --json PATH also writes all results to PATH as JSON.

A module is every directory that has src/{main,test}/{java,kotlin} sources (module = the path before /src/main|test/).
A project with a single module (the repo root) gets only the global row; otherwise one row per module plus a TOTAL row.

Metrics (main = src/main, test = src/test; .java and .kt files, comments removed before counting):
  main_kloc / test_kloc            non-blank lines / 1000
  main_log / test_log              logger calls (log/logger/LOG.<level>( ...), the rules of logging_analysis/analyze2.py (LOG_CALL)
  log_density                      main_log / main_kloc
  main_classes / test_classes      type declarations (class, interface, enum, record, object, @interface), nested ones included
  test_methods                     static test methods (@Test, @ParameterizedTest, @RepeatedTest, @TestFactory, @TestTemplate)
"""
import json
import os
import re
import sys

COMMENT = re.compile(r'//[^\n]*|/\*.*?\*/', re.DOTALL)
LOG_CALL = re.compile(r'\b(?:log|LOG|logger|LOGGER|Logger|_log|_logger|sLog|sLogger|LOGGER_\w+|log_|[A-Z_]*LOG(?:GER)?|[a-z]\w*Logger|[a-z]\w*Log)\s*\.\s*'
                      r'(trace|debug|info|warn|warning|error|fatal|severe|fine|finer|finest|config|atTrace|atDebug|atInfo|atWarn|atError)\s*\(')
TEST_ANN = re.compile(r'^\s*@(?:org\.junit\.(?:jupiter\.api\.)?)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b', re.MULTILINE)
CLASS_DECL = re.compile(r'^[ \t]*(?:@\w+(?:\([^)]*\))?\s+)*'
                        r'(?:(?:public|protected|private|abstract|final|static|sealed|non-sealed|strictfp|open|data|inner|value|annotation|internal|enum)\s+)*'
                        r'(?:class|interface|enum|record|object|@interface)\s+[A-Za-z_]\w*', re.MULTILINE)
SOURCE_DIR = re.compile(r'^(.*?)/?src/(main|test)/(?:java|kotlin)(?:/|$)')
SKIP = {'.git', 'node_modules', 'target', 'build'}
COLUMNS = ['main_kloc', 'main_log', 'log_density', 'test_kloc', 'test_log', 'main_classes', 'test_classes', 'test_methods']


def new_counts():
    return {'main_loc': 0, 'main_log': 0, 'main_classes': 0, 'test_loc': 0, 'test_log': 0, 'test_classes': 0, 'test_methods': 0}


def measure(path, kind, counts):
    with open(path, encoding='utf-8', errors='replace') as fh:
        src = COMMENT.sub('', fh.read())
    counts[f'{kind}_loc'] += sum(1 for l in src.splitlines() if l.strip())
    counts[f'{kind}_log'] += len(LOG_CALL.findall(src))
    counts[f'{kind}_classes'] += len(CLASS_DECL.findall(src))
    if kind == 'test':
        counts['test_methods'] += len(TEST_ANN.findall(src))


def scan(root):
    """{module path relative to root ('.' for root): raw counts}"""
    modules = {}
    for dp, dn, fn in os.walk(root):
        dn[:] = sorted(d for d in dn if d not in SKIP)
        rel = os.path.relpath(dp, root).replace(os.sep, '/')
        m = SOURCE_DIR.match(rel if rel != '.' else '')
        if not m:
            continue
        module, kind = m.group(1) or '.', m.group(2)
        counts = modules.setdefault(module, new_counts())
        for f in fn:
            if f.endswith(('.java', '.kt')):
                measure(os.path.join(dp, f), kind, counts)
    return dict(sorted(modules.items()))


def finish(c):
    kloc = c['main_loc'] / 1000
    return {'main_kloc': round(kloc, 1), 'main_log': c['main_log'],
            'log_density': round(c['main_log'] / kloc, 1) if kloc else 0.0,
            'test_kloc': round(c['test_loc'] / 1000, 1), 'test_log': c['test_log'],
            'main_classes': c['main_classes'], 'test_classes': c['test_classes'], 'test_methods': c['test_methods']}


def table(rows):
    """rows: [(name, finished metrics)] -> aligned text"""
    name_w = max([len('module')] + [len(n) for n, _ in rows])
    cells = [[str(m[col]) for col in COLUMNS] for _, m in rows]
    widths = [max(len(col), *(len(r[i]) for r in cells)) for i, col in enumerate(COLUMNS)]
    sep = '  '
    lines = [sep.join(['module'.ljust(name_w)] + [col.rjust(w) for col, w in zip(COLUMNS, widths)])]
    lines.append(sep.join(['-' * name_w] + ['-' * w for w in widths]))
    for (name, _), r in zip(rows, cells):
        lines.append(sep.join([name.ljust(name_w)] + [v.rjust(w) for v, w in zip(r, widths)]))
    return lines


def main():
    args = sys.argv[1:]
    json_path = None
    if '--json' in args:
        i = args.index('--json')
        json_path = args[i + 1]
        del args[i:i + 2]
    projects = args or sorted(p for p in os.listdir('work') if os.path.isdir(os.path.join('work', p, 'src')))

    out = {}
    for p in projects:
        modules = scan(os.path.join('work', p, 'src'))
        total = new_counts()
        for c in modules.values():
            for k, v in c.items():
                total[k] += v
        out[p] = {'global': finish(total), 'modules': {m: finish(c) for m, c in modules.items()}}

        print(f'== {p}  ({len(modules)} module{"" if len(modules) == 1 else "s"})')
        if list(modules) == ['.']:
            rows = [('global', out[p]['global'])]
        else:
            rows = list(out[p]['modules'].items()) + [('TOTAL', out[p]['global'])]
        print('\n'.join(table(rows)), end='\n\n', flush=True)

    if json_path:
        with open(json_path, 'w') as fh:
            json.dump(out, fh, indent=1)
        print('wrote', json_path)


main()
