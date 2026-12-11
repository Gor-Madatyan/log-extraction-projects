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
