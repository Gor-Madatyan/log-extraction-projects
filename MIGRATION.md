# Migration to a single log-extraction repository

This page takes the log-extraction work from eleven GitHub forks to one repository. It ends at the point
where the forks can be deleted without losing anything.

Contents:
[End state](#end-state) ·
[Where things stand](#where-things-stand-2026-12-02) ·
[Target layout](#target-layout) ·
[Step 1 Freeze the forks](#step-1-freeze-the-forks) ·
[Step 2 Create the repository](#step-2-create-the-repository) ·
[Step 3 Import the harnesses](#step-3-import-the-harnesses-with-history) ·
[Step 4 Build from the pinned upstream](#step-4-build-from-the-pinned-upstream) ·
[Step 5 Move the generated data](#step-5-move-the-generated-data) ·
[Step 6 Fix paths in scripts and docs](#step-6-fix-paths-in-scripts-and-docs) ·
[Step 7 Verify each project](#step-7-verify-each-project) ·
[Step 8 Publish](#step-8-publish-the-repository) ·
[Step 9 Delete the forks](#step-9-delete-the-forks) ·
[After the migration](#after-the-migration)

## End state

- `log-extraction-projects/` is one git repository. It holds `PROCEDURE.md`, `log-record-standard/` and
  one folder per project under `projects/`.
- No upstream source is committed. Each project names its upstream repository and a pinned
  commit, and the build fetches that commit.
- The harness history from the forks is kept in the new repository.
- Generated data (`runs/`, `output/`, about 14 GB) sits in `data/`, outside git.
- Every project builds and passes a smoke run from the new layout.
- The eleven forks under `Gor-Madatyan/*-test-extraction` and their local clones can be deleted.

Migration rule: **move, don't refactor.** Shared extractor code, single-sourced extension schemas
and similar clean-ups come after this page is done ([After the migration](#after-the-migration)).
That keeps every difference in the smoke-run comparison down to the move itself.

## Progress

| Step | State |
|---|---|
| 1 Freeze the forks | Done 2026-12-02, except 1.4: the data backup was **skipped by decision** (2026-12-02). `data/` is the only copy |
| 2 Create the repository | Done 2026-12-02 |
| 3 Import the harnesses | Done 2026-12-02 |
| 4 Build from the pinned upstream | Done 2026-12-02 |
| 5 Move the generated data | Done 2026-12-02 (`mv`, same disk) |
| 6 Fix paths in scripts and docs | Done 2026-12-02 |
| 7 Verify each project | Done 2026-12-02: all eleven pass |
| 8 Publish | Done 2026-12-02: pushed to `Gor-Madatyan/log-extraction-projects` (public), tag `migrated-from-forks`, fresh-clone check passed |
| 9 Delete the forks | Done 2026-12-03: GitHub forks deleted (all eleven return 404), local fork folders deleted (1.5 GB) and removed from `.gitignore` |

## Where things stand (2026-12-02)

The survey behind this page found the following.

- **The harnesses don't change upstream files.** In every fork, everything except two small
  files sits inside `log-extraction/`. The exceptions are `MODULES.md` (signservice) and the
  root `README.md` plus `test-logs/` (pf4j). No patches need to be carried over.
- **Every base commit is in upstream.** The commit each harness starts from exists in the upstream
  repository and is reachable from its default branch. So after the fork is deleted, the pin
  still resolves.
- **Every Dockerfile uses the fork root as its build context.** Each one copies the upstream
  sources from there and the harness from `log-extraction/`. They all exclude `.git`, so no build
  needs git metadata.
- **The generated data is local only.** `runs/` and `output/` are gitignored in every fork, so the
  only copy is on this machine.
- **Two run manifests point at fork-only commits.** `git_commit` in microcks's one `run.json` is
  `1220839942a94dec11205016ef655ccb558ae06e`, and in pf4j's it is
  `dc5808a225390e5e13d6140ce36dd12c32485753`. Both are harness commits that disappear with the
  forks. All other manifests record the upstream base commit.

| Project id | Local folder | Upstream | Base commit (pin) | Harness branch @ head | Harness commits | Open work | Generated data |
|---|---|---|---|---|---|---|---|
| `ai-git-bot` | `ai-git-bot-test-extraction` | `tmseidel/ai-git-bot` | `a2f91a354a65ffc98c429518eb018ee2eed769f4` | `test-extraction` @ `68fc648` | 1 | none | 105 MB |
| `atlasmap` | `atlasmap-test-extraction` | `atlasmap/atlasmap` | `6c07fff605dc040c40e6addbfe5b6111ee61a0be` | `test-extraction` @ `3240d44` | 1 | 2 modified, 4 new (Phases 6–7) | 874 MB |
| `bchemxtract` | `BChemXtract-test-extraction` | `Beilstein-Institut/BChemXtract` | `eab10875a732c64be7e0fe73f9aba45fdbc59857` | `main` @ `eab1087` (Step 1 creates `log-extraction`) | **0** | whole `log-extraction/` untracked | 7.8 GB |
| `dependency-check` | `DependencyCheck-test-extraction` | `dependency-check/DependencyCheck` | `d6c51356c1e4f175d6c36460f6e7a42b38ef098b` | `test-extraction` @ `6d5315b` | 1 | none | 287 MB |
| `dm-ai` | `dm.ai` | `epam/dm.ai` | `30e0bc11072db6ab65dabb364b50f73346b33469` | `log-extraction` @ `5665eb2` | 2 | none | 1.1 GB |
| `javarosa` | `javarosa` | `getodk/javarosa` | `56a1a55fd67b2bd2dd66bb0730d6df6ca9ec3ab5` | `test-extraction` @ `c4010ef` | 1 | 3 modified, 2 new (Phases 6–7) | 1.6 GB |
| `metastore2` | `metastore2-test-extraction` | `kit-data-manager/metastore2` | `7c8dec28896e310937a1e5b5f4d9621edbda2f96` | `main` (= `logpath-log-extraction`) @ `381bc45` | 1 | none | 904 MB |
| `microcks` | `microcks-test-extraction` | `microcks/microcks` | `dada0b444657328a0a78161c58bb425bf579af9f` | `feat/test-log-extraction` @ `6d95106` | 3 | none | 291 MB |
| `openapi-generator` | `openapi-generator-test-extraction` | `OpenAPITools/openapi-generator` | `16ca4215876e9960d21528de5aca88890f27743c` | `test-extraction` @ `3dcb441` | 1 | none | 1.1 GB |
| `pf4j` | `pf4j-test-extraction` | `pf4j/pf4j` | `beb598090b6f58ce78988cb781ee71c289131df1` | `log-extraction` @ `c84f0be` | 5 | `.DS_Store` only | 42 MB |
| `signservice` | `signservice-test-extraction` | `swedenconnect/signservice` | `8b5d67a3526379b9bc762965eadb9455ef680e8c` | `log-extraction-harness` @ `b0572d4` | 2 | none | 114 MB |

The project id is the name already used for the extension schema in
`log-record-standard/extensions/<id>.schema.json` and for the Docker image `<id>-test-logs`.

Things that need care, per project:

- **bchemxtract**: the harness has never been committed, so there is no history to import. It
  is copied as one commit in Step 3. Its two build logs at the repository root
  (`bchem-build.log`, `bchem-build-clean.log`) go to `data/bchemxtract/`.
- **dm-ai**: upstream has a git submodule (`agents`) that was never initialised in the fork. The
  pinned checkout leaves it empty too, which matches how the current harness was built and run.
- **microcks**: the Dockerfile copies 11 upstream paths one by one, and there is an extra data
  folder (`runs-shared-jvm/`).
- **ai-git-bot**: the Dockerfile copies 3 upstream paths.
- **pf4j**: the oldest layout (`capture/`, `run-tests.sh` and Python tools at the top of
  `log-extraction/`). Its build stage copies the whole context (`COPY . .`). The fork's root
  `README.md` was replaced with a harness landing page. `test-logs/` (1.9 MB of JSONL) is
  committed data from before the standard.
- **signservice**: `MODULES.md` sits at the fork root and the harness docs link to it as
  `../MODULES.md`.

## Target layout

```
log-extraction-projects/          # the repository
  README.md                       # what the repository is, list of projects and their sources
  PROCEDURE.md
  MIGRATION.md                    # this page; delete when done
  log-record-standard/
  tools/
    fetch-upstream.sh             # check out a project's pinned upstream into work/<id>/src
    build.sh                      # build a project's image from projects/<id> + the upstream checkout
  projects/
    <id>/                         # was <fork>/log-extraction/
      upstream.env                # UPSTREAM_URL, UPSTREAM_COMMIT
      Dockerfile
      Dockerfile.dockerignore
      extractor/ docker/ schema/ scripts/ analysis/
      SCHEMA.md USAGE.md DETERMINISM.md README.md
  data/<id>/                      # gitignored: runs/, output/, anything a run writes
  work/<id>/                      # gitignored: upstream checkout, rebuilt at will
```

`upstream.env`, for example `projects/javarosa/upstream.env`:

```bash
UPSTREAM_URL=https://github.com/getodk/javarosa.git
UPSTREAM_COMMIT=56a1a55fd67b2bd2dd66bb0730d6df6ca9ec3ab5
```

The image name is always `<id>-test-logs`, so it is not stored.

**How a build works.** The build context is `projects/<id>/`, so the harness files are at the
top of it. The upstream sources come in as a second, named build context called `upstream`. It is
a clean checkout of the pinned commit in `work/<id>/src`, with no `.git` and no build outputs.
`GIT_COMMIT` is always the pinned upstream commit. That is what `run.json` `git_commit` is
defined as ("commit of the system under test"), and it stops harness commits from leaking into it.

## Step 1 Freeze the forks

Nothing is moved yet. This step makes sure every fork's GitHub copy and local copy hold everything.

1. Commit and push the open Phase 6–7 work:
   - `atlasmap-test-extraction` on `test-extraction`: `log-extraction/SCHEMA.md`, `USAGE.md`,
     `DETERMINISM.md`, `README.md`, `analysis/`, `scripts/run-repeated.sh`.
   - `javarosa` on `test-extraction`: `log-extraction/SCHEMA.md`, `USAGE.md`,
     `analysis/determinism.py`, `DETERMINISM.md`, `README.md`.
   - `BChemXtract-test-extraction`: create a branch `log-extraction` from `main`, commit
     `log-extraction/`, and push it. Its `.gitignore` already keeps out `output/`, `runs/` and
     `extractor/target/`. If you commit it here, Step 3 can import it like the others.
2. In `pf4j-test-extraction`, discard the `.DS_Store` change: `git checkout -- .DS_Store`.
3. Check that every fork is clean and pushed:

   ```bash
   for d in */.git; do d=${d%/.git}; printf '%-36s %s  %s\n' "$d" "$(git -C "$d" status --porcelain | wc -l | tr -d ' ') dirty" "$(git -C "$d" rev-list --count @{u}..HEAD 2>/dev/null || echo '?') unpushed"; done
   ```

   Every line should read `0 dirty  0 unpushed`. `?` means the branch has no upstream branch set,
   so check it by hand.
4. **Back up the generated data.** This is the only copy (about 14 GB). Copy each fork's
   `log-extraction/runs*`, `log-extraction/output` and the two `bchem-*.log` files to an external
   drive or archive storage before going further.

Done when: all forks are clean and pushed, and the backup exists.

## Step 2 Create the repository

Run this in `log-extraction-projects/`. The fork folders stay where they are until Step 9 and are
ignored meanwhile.

```bash
git init -b main
```

`.gitignore`:

```gitignore
# Generated and fetched content
/data/
/work/
**/extractor/target/
.DS_Store
*.log

# Old fork clones, until Step 9
/ai-git-bot-test-extraction/
/atlasmap-test-extraction/
/BChemXtract-test-extraction/
/DependencyCheck-test-extraction/
/dm.ai/
/javarosa/
/metastore2-test-extraction/
/microcks-test-extraction/
/openapi-generator-test-extraction/
/pf4j-test-extraction/
/signservice-test-extraction/
```

Add `tools/fetch-upstream.sh`:

```bash
#!/usr/bin/env bash
# Check out the pinned upstream commit of a project into work/<id>/src.
# Usage: tools/fetch-upstream.sh <id>
set -euo pipefail
root=$(git rev-parse --show-toplevel)
id=${1:?usage: fetch-upstream.sh <id>}
source "$root/projects/$id/upstream.env"
cache="$root/work/$id/repo.git"
src="$root/work/$id/src"
[ -d "$cache" ] || git init -q --bare "$cache"
git -C "$cache" fetch -q --depth 1 "$UPSTREAM_URL" "$UPSTREAM_COMMIT"
rm -rf "$src" && mkdir -p "$src"
git --git-dir="$cache" --work-tree="$src" checkout -q -f "$UPSTREAM_COMMIT" -- .
echo "$UPSTREAM_COMMIT" > "$root/work/$id/commit"
```

This uses `checkout` instead of `git archive` on purpose: `archive` honours `export-ignore` in
upstream's `.gitattributes` and could drop files the tests need. GitHub allows fetching a single
commit by its hash.

Add `tools/build.sh`:

```bash
#!/usr/bin/env bash
# Build <id>-test-logs from projects/<id> and the pinned upstream checkout.
# Usage: tools/build.sh <id> [extra docker build arguments]
set -euo pipefail
root=$(git rev-parse --show-toplevel)
id=${1:?usage: build.sh <id> [docker build args]}; shift
source "$root/projects/$id/upstream.env"
if [ "$(cat "$root/work/$id/commit" 2>/dev/null)" != "$UPSTREAM_COMMIT" ]; then
  "$root/tools/fetch-upstream.sh" "$id"
fi
docker build \
  -f "$root/projects/$id/Dockerfile" \
  --build-context upstream="$root/work/$id/src" \
  --build-arg GIT_COMMIT="$UPSTREAM_COMMIT" \
  -t "$id-test-logs" "$@" \
  "$root/projects/$id"
```

Commit `.gitignore`, `tools/`, `PROCEDURE.md`, `log-record-standard/` and this page as the first
commit.

Done when: `git status` in `log-extraction-projects/` shows nothing from the fork folders.

## Step 3 Import the harnesses with history

Each fork's harness commits are rewritten so `log-extraction/` becomes `projects/<id>/`. Then they
are merged into the new repository. Upstream commits drop out because they touch none of the kept
paths. This needs [git-filter-repo](https://github.com/newren/git-filter-repo)
(`brew install git-filter-repo`).

For each project, with `ID`, `DIR` and `BRANCH` from the table:

```bash
ID=javarosa DIR=javarosa BRANCH=test-extraction
rm -rf "../_import/$ID"
git clone -q --single-branch --branch "$BRANCH" --no-local "$DIR" "../_import/$ID"
git -C "../_import/$ID" filter-repo --force \
  --path log-extraction/ --path-rename "log-extraction/:projects/$ID/"
git fetch -q "../_import/$ID" "$BRANCH"
git merge --allow-unrelated-histories --no-edit -m "Import $ID harness from $DIR@$BRANCH" FETCH_HEAD
```

Extra paths for two projects:

- **signservice**: also keep `MODULES.md` by adding
  `--path MODULES.md --path-rename MODULES.md:projects/signservice/MODULES.md`.
- **pf4j**: keep only `log-extraction/`. The root `README.md` was a landing page for the fork
  repository, so it is not imported. Its text is already covered by `log-extraction/README.md`.
  Move `test-logs/` (the data from before the standard) to `data/pf4j/test-logs/` in Step 5.

If `bchemxtract` was not committed in Step 1, copy it instead:
`rsync -a --exclude output --exclude runs --exclude extractor/target BChemXtract-test-extraction/log-extraction/ projects/bchemxtract/`,
then commit.

After every import, write `projects/<id>/upstream.env` from the table and commit it.

Done when: `projects/` has all eleven folders, each with its `upstream.env`. Also, `git log --
projects/<id>` shows that project's harness commits, with their original authors and dates.
Delete `../_import/` afterwards.

## Step 4 Build from the pinned upstream

Change each `projects/<id>/Dockerfile` so the build context is the harness folder and the upstream
sources come from the `upstream` context:

| Before | After |
|---|---|
| `COPY log-extraction/<path> …` | `COPY <path> …` |
| `COPY --exclude=log-extraction . .` | `COPY --from=upstream . .` |
| `COPY <upstream path> …` (e.g. microcks's `COPY pom.xml eclipse-formatter.xml ./`) | `COPY --from=upstream <upstream path> …` |
| Header comment `docker build -f log-extraction/Dockerfile … .` | `tools/build.sh <id>` |

Nothing else in the Dockerfile changes: stages, `WORKDIR`s, `ARG GIT_COMMIT` and the entrypoint
stay as they are.

Rewrite `projects/<id>/Dockerfile.dockerignore` for the new context. Drop the `log-extraction/`
prefix from every pattern. Drop patterns for upstream paths such as `.git`, `**/build` and
`.gradle`, because the upstream checkout is already clean. The file now only needs to keep out the
harness's own build outputs (`extractor/target`) and anything a script may still write inside the
folder.

Special cases:

- **pf4j**: the build stage starts with `COPY . .` and expects upstream at the top with the harness
  under `log-extraction/`. Replace it with:

  ```dockerfile
  COPY --from=upstream . .
  COPY . log-extraction/
  ```

  The rest of that stage then works unchanged.
- **microcks** (11 upstream `COPY` lines) and **ai-git-bot** (3): every `COPY` without
  `log-extraction/` and without `--from=` is an upstream copy and gets `--from=upstream`.

To review what is left, list every `COPY` that reads from the main context:

```bash
grep -nE '^COPY' projects/*/Dockerfile | grep -v -- '--from='
```

Every line must name a harness path that exists in `projects/<id>/` (such as `extractor/`,
`docker/` or `schema/`). Anything else is an upstream copy that still needs `--from=upstream`.

Done when: `tools/build.sh <id>` succeeds for every project.

## Step 5 Move the generated data

The data stays on the same disk, so `mv` is instant. Run this from `log-extraction-projects/`. It skips
paths that don't exist:

```bash
mv_data() { local id=$1; shift; mkdir -p "data/$id"; for p in "$@"; do [ -e "$p" ] && mv "$p" "data/$id/"; done; }
mv_data ai-git-bot        ai-git-bot-test-extraction/log-extraction/{runs,output}
mv_data atlasmap          atlasmap-test-extraction/log-extraction/runs
mv_data bchemxtract       BChemXtract-test-extraction/log-extraction/{runs,output} bchem-build.log bchem-build-clean.log
mv_data dependency-check  DependencyCheck-test-extraction/log-extraction/runs
mv_data dm-ai             dm.ai/log-extraction/{runs,output}
mv_data javarosa          javarosa/log-extraction/{runs,output}
mv_data metastore2        metastore2-test-extraction/log-extraction/{runs,output}
mv_data microcks          microcks-test-extraction/log-extraction/{runs,runs-shared-jvm,output}
mv_data openapi-generator openapi-generator-test-extraction/log-extraction/{runs,output}
mv_data pf4j              pf4j-test-extraction/log-extraction/output pf4j-test-extraction/test-logs
mv_data signservice       signservice-test-extraction/log-extraction/{runs,output}
```

`pf4j-test-extraction/test-logs` is tracked in the fork, so the move shows up there as a deletion.
That doesn't matter, because the fork is not used any more.

Then fix the two manifests that point at fork-only commits. The source those runs tested was the
base commit plus the harness, so the system under test is the base commit.

| File | `git_commit` now | Set to |
|---|---|---|
| microcks's `run.json` under `data/microcks/` | `1220839942a94dec11205016ef655ccb558ae06e` | `dada0b444657328a0a78161c58bb425bf579af9f` |
| pf4j's `run.json` under `data/pf4j/` | `dc5808a225390e5e13d6140ce36dd12c32485753` | `beb598090b6f58ce78988cb781ee71c289131df1` |

Record the change, with the old values, in each project's `DETERMINISM.md` or `README.md`, wherever
that run is cited.

Check that every manifest now names its pin:

```bash
for id in $(ls projects); do source projects/$id/upstream.env; find data/$id -name run.json -print0 | xargs -0 grep -L "$UPSTREAM_COMMIT" | sed "s|^|WRONG COMMIT: |"; done
```

Done when: the check prints nothing, and no fork has `runs*/` or `output/` left in
`log-extraction/`.

## Step 6 Fix paths in scripts and docs

**Scripts** (`projects/*/scripts/*.sh`, pf4j's `run-tests.sh`):

- Replace `docker build -f log-extraction/Dockerfile …` with `tools/build.sh <id>`.
- Replace output paths like `$PWD/log-extraction/output/<x>`, `$PWD/log-extraction/runs/<x>`,
  `$PWD/out` and `$PWD/det/…` with `$ROOT/data/<id>/…`, using
  `ROOT=$(git rev-parse --show-toplevel)`. Scripts should then work from any folder.

**Docs** (`SCHEMA.md`, `USAGE.md`, `DETERMINISM.md`, `README.md`, `EXTENSION.md`, `docker.md`):

- Links to `../../log-record-standard/…` and `../../PROCEDURE.md` stay correct, because
  `projects/<id>/` is as deep as `<fork>/log-extraction/` was.
- signservice: `../MODULES.md` → `MODULES.md`.
- Command examples: `docker build …` → `tools/build.sh <id>`; `-v "$PWD/out:/output"` →
  `-v "$PWD/data/<id>/out:/output"` run from the repository root;
  `python3 log-record-standard/tools/validate.py <Fork>/out --extension <Fork>/log-extraction/schema/…`
  → `python3 log-record-standard/tools/validate.py data/<id>/out --extension projects/<id>/schema/…`.
  ai-git-bot uses `../log-record-standard/…`, which becomes `log-record-standard/…`.
- Mentions of "the fork", the fork's GitHub URL, or "this repository" meaning the fork.

To find what is left:

```bash
grep -rnE 'log-extraction/|-test-extraction|git rev-parse HEAD|\.\./MODULES|\$PWD/(out|det|log-extraction)|Gor-Madatyan/' projects/ tools/
```

**PROCEDURE.md**: rewrite "How to use this page" and the conventions for the new layout. A new
project now starts with `projects/<id>/upstream.env` and a pinned commit instead of a fork clone,
and its Dockerfile follows Step 4 from the start. Phase 2's paths and the image build command change
to match. Phases 3–7 also need their output paths changed to `data/<id>/`.

Add a root `README.md`: what the repository is (test-log extraction harnesses; the first eleven
projects come from the LogPath dataset, later ones may come from other sources), the layout, how
to build and run a project, and the project table (id, source dataset, upstream, pin, Phase 6
scope).

Done when: the grep only finds intentional mentions (for example the history notes in Step 5).

## Step 7 Verify each project

For each project, check that the new layout behaves exactly like the fork. Use a small
`TEST_CLASSES` selection, such as the sample in `scripts/sample-classes.txt` where there is one,
or a few classes from the Phase 5 selection. Don't use the whole suite.

1. `tools/fetch-upstream.sh <id>` and `tools/build.sh <id>` succeed.
2. A smoke run with the selection writes `app-logs.jsonl`, `harness-logs.jsonl` and `run.json`
   to `data/<id>/…`.
3. `run.json` `git_commit` equals `UPSTREAM_COMMIT`.
4. `python3 log-record-standard/tools/validate.py data/<id>/<run> --extension projects/<id>/schema/log-record.schema.json`
   prints `OK`.
5. Compare the smoke run with an existing run of the same classes from before the migration,
   using the project's determinism tool (`analysis/`, or `compare_runs.py` for pf4j). After
   normalisation, the differences must be no bigger than the ones `DETERMINISM.md` already
   reports. The extractor code and the upstream sources are unchanged, so a new kind of
   difference points to a mistake in Step 4 or 6.

Track it here:

| Project | Build | Smoke run | Pinned `git_commit` | Validator | Same as fork |
|---|---|---|---|---|---|
| ai-git-bot | ok | ok | ok | `OK` | 3 classes, 14 tests: same; 1 session differs only in a Spring start-up duration (known) |
| atlasmap | ok | ok | ok | `OK` | 3 classes in 3 modules, 22 tests: identical |
| bchemxtract | ok | ok | ok | `OK` | 3 classes, 5 tests, 68,512 app records: identical |
| dependency-check | ok | ok | ok | `OK` | 3 classes, 36 tests: identical after masking (known values) |
| dm-ai | ok | ok | ok | `OK` | 3 classes, 230 tests: identical after masking (known values) |
| javarosa | ok | ok | ok | `OK` | 2 classes, 81 tests: identical after masking (dates and times, known) |
| metastore2 | ok | ok | ok | `OK` | 3 classes, 45 tests: identical |
| microcks | ok | ok | ok | `OK` | 2 classes, 41 tests: identical |
| openapi-generator | ok | ok | ok | `OK` | 3 classes, 50 tests: identical |
| pf4j | ok | ok | ok | `OK` | 2 classes, 46 tests: same structure; only plugin listing order differs (known, DETERMINISM.md) |
| signservice | ok | ok | ok | `OK` | 2 classes, 45 tests: identical |

Start with pf4j (smallest, but the odd layout) and javarosa (typical layout) before doing the rest.

Done 2026-12-02. Each smoke run was compared with a run of the same selection on the image built
from the fork (`<id>-test-logs:fork`, kept from Step 4), using the project's determinism tool.
Record counts, test outcomes and execution order were identical in every project. Outputs and
comparison reports are in `data/<id>/migration-check/` (`new/`, `fork/`, `compare.*`).

## Step 8 Publish the repository

1. Create the new GitHub repository (empty, no README) and push `main`.
2. Tag the state the forks were migrated from, so it can be cited:
   `git tag -a migrated-from-forks -m "All harnesses imported from the */-test-extraction forks"`
   and push the tag.
3. Clone it fresh into a scratch folder. Run `tools/build.sh pf4j` and a pf4j smoke run there,
   to prove nothing depends on files outside git.

Done 2026-12-02. `main` and the tag `migrated-from-forks` are on
`git@github.com:Gor-Madatyan/log-extraction-projects.git` (public; the history was scanned for
secrets first and none were found). In a fresh clone, `tools/build.sh pf4j` succeeded, and the
smoke run (`DefaultPluginManagerTest,LoadPluginsTest`) passed 46/46 with the pinned `git_commit`
and validator `OK`. It matched the Step 7 run record for record (1440/1440 positions; same
structure). Output is in `data/pf4j/migration-check/fresh-clone/`, and the comparison is in
`compare-fresh-clone.txt`.

## Step 9 Delete the forks

Go through this list first. Every item must hold:

- [ ] Step 7's table is complete for all eleven projects.
- [ ] The new repository is pushed, and the fresh-clone check in Step 8 passed.
- [ ] `git log -- projects/<id>` matches the fork's harness commits for every project with history
      (`bchemxtract` excepted if it was copied).
- [ ] `data/` holds all generated data, and the Step 1 backup is still there.
- [ ] No `log-extraction/` folder in the fork clones holds untracked files:
      `for d in */log-extraction; do git -C "${d%/log-extraction}" status --porcelain --ignored -- log-extraction; done`
      prints nothing but build outputs (`target/`).
- [ ] No document, paper draft or `run.json` refers to a fork URL or a fork-only commit
      (`grep -rn 'Gor-Madatyan/' projects/ data/ PROCEDURE.md README.md`).
- [ ] Each fork has no branch with your own work beyond the harness branch in the table. The
      survey found none, but check again:
      `git -C <DIR> log --oneline --author='Gor Madatyan' --all --not <BRANCH>` prints nothing.

Checklist run 2026-12-03:

- Step 7 table: complete, all eleven pass.
- Pushed and fresh-clone check: done (Step 8).
- History: for every project, each fork commit touching `log-extraction/` (author, date,
  subject) is in `git log -- projects/<id>`, and every harness branch equals its `origin/` branch.
- `data/`: holds all generated data (no `runs/`/`output/` left in the clones; pf4j `test-logs/`
  is in `data/pf4j/test-logs/`). **No Step 1 backup exists** (skipped by decision), so `data/` is
  the only copy. This item does not hold as written.
- Untracked files in `log-extraction/`: only build outputs, plus a `__pycache__/` in
  openapi-generator. The only other change in any clone is pf4j's `test-logs/`, deleted because
  it was moved to `data/` in Step 5 (it is still in the fork's git history).
- Fork references: none in `projects/`, `tools/`, `log-record-standard/`, `PROCEDURE.md` or
  `README.md`. In `data/`, only `migration-check/fork/run.json` for microcks and pf4j record
  fork-only commits. That is expected, because those runs came from the `:fork` images built
  for the Step 7 comparison.
- Other branches: each fork has only its default branch and the harness branch, on GitHub and
  locally. No commits by Gor Madatyan sit outside the harness branch, and no clone has stashes.

Then:

1. **On GitHub.** Deleting a repository cannot be undone. If you're unsure, first archive the fork
   (read-only, still visible: `gh repo archive Gor-Madatyan/<fork> --yes`) and delete it later.
   To delete:

   ```bash
   gh auth refresh -h github.com -s delete_repo
   ```

   ```bash
   gh repo delete Gor-Madatyan/<fork> --yes
   ```

   The forks are `ai-git-bot-test-extraction`, `atlasmap-test-extraction`,
   `BChemXtract-test-extraction`, `DependencyCheck-test-extraction`, `dm.ai-test-extraction`,
   `javarosa-test-extraction`, `metastore2-test-extraction`, `microcks-test-extraction`,
   `openapi-generator-test-extraction`, `pf4j-test-extraction` and `signservice-test-extraction`.
   Deleting a fork does not affect the upstream repository.
2. **Locally.** Delete the eleven fork folders (about 1.5 GB of upstream source and build outputs
   once the data has moved), and remove their entries from `.gitignore`.
3. Delete this page, or move it to `docs/` as a record, and commit.

## After the migration

These are not part of the migration, but the single repository makes them possible:

- **Shared extractor code.** The `extractor/` modules (about 100 KB each) are near copies of each
  other. Move the common part to a `common/` module that each harness builds on.
- **One copy of each extension schema.** `projects/<id>/schema/log-record.schema.json` is
  duplicated in `log-record-standard/extensions/<id>.schema.json`. Keep one and reference it from
  the other.
- **Shared analysis.** The determinism scripts in `analysis/` could become one tool next to
  `log-record-standard/tools/`.
- **pf4j's layout.** Bring it in line with the others (`extractor/`, `scripts/`, `analysis/`).
- **Upgrading a pin.** Moving a project to a newer upstream commit is now a one-line change to
  `upstream.env`, followed by Step 7's checks.
- **Data storage.** If the generated data needs to be shared or cited, publish it per project and
  pin (for example as a Zenodo record or a release asset) instead of committing it.
