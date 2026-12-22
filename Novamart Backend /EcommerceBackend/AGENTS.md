# Guidance for Coding Agents

## Source of truth

- Source code is the ultimate source of truth. Documentation is a map of the system, not a replacement for source code.
- Before changing code, inspect both the relevant documentation and the actual implementation. If they disagree, trust the code and correct the documentation when appropriate.
- Do not infer behavior from a package name or an outdated document.

## Required workflow

Follow this sequence for non-trivial work:

**UNDERSTAND → PLAN → IMPLEMENT → TEST → REVIEW → DOCUMENT**

1. **Understand:** Trace the affected flow through the implementation before proposing a change.
2. **Plan:** Identify related modules, dependencies, side effects, and edge cases.
3. **Implement:** Keep the change focused; do not make unrelated changes.
4. **Test:** Run relevant tests after code changes and report what was run.
5. **Review:** Inspect the final diff for correctness, unintended changes, and missing coverage.
6. **Document:** Update documentation when behavior or architecture changes.

## Engineering considerations

When relevant to a change, consider:

- Edge cases and invalid inputs.
- N+1 queries and unnecessary database calls.
- Transaction boundaries and partial failures.
- Race conditions, locking, and idempotency.
- Authentication, authorization, and other security concerns.
- Caching and stale data.
- External API/service failures, timeouts, and retries.
- Performance and resource use.

Explain important implementation decisions in the completion summary. Do not make unrelated changes.

## Documentation maintenance

- Treat source code as the ultimate truth; record source/documentation discrepancies explicitly.
- Before modifying a feature, read its feature guide and inspect the implementation.
- Update the relevant feature guide when behavior changes; update `docs/API.md` for endpoint changes and business-flow/state-machine docs for flow or status changes.
- Update `docs/engineering/SECURITY.md`, `PERFORMANCE.md`, `CONCURRENCY.md`, `IDEMPOTENCY.md`, `TRANSACTIONS.md`, or `CONSISTENCY.md` when changes affect those concerns.
- Record architectural decisions and supersession in `docs/decisions/ADR.md`; inspect existing ADRs before architecture changes.
- Update cross-module dependency/business-flow docs when a change crosses module boundaries; add important demonstrated concepts to `docs/learning/`.
- Never place secrets or credential values in documentation.
- When evidence depends on deployment, provider, database isolation, or untested behavior, write **Requires runtime verification**.
