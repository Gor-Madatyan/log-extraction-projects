# Project rules

## Documentation: no statements that go stale

Do not write anything into a document that is likely to change and then become obsolete without
anyone noticing. A document describes how things work and why, not the current state of the
repository, of the runs or of the other documents.

Do not document:

- Which projects, studies, runs or harnesses currently use, satisfy or exemplify something
  ("both existing determinism studies use these masks", "the six existing harnesses").
- Counts, sizes, versions, dates, run results or status that will change ("17 classes", "phases 0–7
  done").
- Lists that mirror something the code or the file system already states, such as all files in a
  folder or all projects that exist.
- Temporary workarounds or the current state of a work in progress, unless the document is explicitly a
  status or changelog document.

Instead:

- State the rule, the contract or the reason, which holds regardless of who currently follows it.
- Link to the source of truth (a file, a schema, a script) instead of copying its content.
- If an example is needed, mark it as an example and keep it independent of what currently exists.

Before finishing a documentation change, reread the new text and remove every sentence that would
become wrong if another project were added, a run were repeated or a value were changed.

## One work mode at a time

Each working session is in exactly one mode:

- **Harness work**: changes to an extraction harness, including its code, tests and runs.
- **Specification/documentation work**: changes to specifications, procedures and documentation.

Do not mix the two modes in one session, and do not touch files of the other mode while working in
the current one.

If a task appears to need a switch of mode (for example, a harness run reveals a gap in the
specification, or a documentation change requires a harness change), stop at that point. Report
what was found and which mode the switch would move into, then ask the user before continuing.
Do not make the switch on your own judgment.

**Why:** Mixing the modes makes changes hard to review, and lets the specification and the
implementations drift apart without anyone noticing.
