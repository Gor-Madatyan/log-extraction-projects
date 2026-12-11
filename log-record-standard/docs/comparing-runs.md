# Comparing runs: normalisation masks

Raw messages carry run-specific values. To compare runs or mine templates from messages, mask them
**in this order**; each level includes the previous ones.

| Level | Mask | Pattern (Python `re`) | Placeholder |
|---|---|---|---|
| L1 | timestamps | `\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z\|[+-]\d{2}:?\d{2})?` | `<TS>` |
| | time of day | `\b\d{2}:\d{2}:\d{2}(?:\.\d+)?\b` | `<TIME>` |
| | epoch millis | `\b1[6-9]\d{11}\b` | `<EPOCHMS>` |
| L2 | run-specific identifiers | project-defined (see below) | project-defined |
| L3 | temp paths | `/tmp/[^\s,;\]\)"']+` | `<TMP>` |
| | host:port | `\b(?:localhost\|127\.0\.0\.1\|host\.docker\.internal):\d{2,5}\b` | `<HOST>:<PORT>` |
| | IPv4 | `\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b` | `<IP>` |
| L4 | numbers | `\d+(?:\.\d+)?` | `<N>` |

## L2: project-defined identifiers

L2 masks identifiers whose values change between runs of the same test, such as generated ids,
hashes and tokens. The set of identifier formats is open-ended, so the standard does not fix a
pattern list. Each project:

- defines the patterns and placeholders that fit what it logs, and documents them in its own docs
  so that a comparison can be reproduced;
- applies them after L1, so timestamps are not mistaken for ids, and before L3 and L4, so digits
  inside ids are not masked as numbers;
- orders them from most to least specific, so a narrow format is not swallowed by a broader one;
- uses stable placeholders, so equal templates stay equal across runs.


Match tests across runs by `session.key`, never by `seq` or time. Prefer `statement_id` sequences
over message text: they need no masking.
