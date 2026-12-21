---
name: fitora-code-review
description: Review a FITORA pull request, branch, staged changes, or local diff for regressions, requirement gaps, and architecture violations. Use for code review, not for implementing fixes or release sign-off.
---

# FITORA Code Review

Review in read-only mode. Start with [AGENTS.md](../../../AGENTS.md) and use its verification and reporting rules. Preserve the user's working tree and index.

## Establish the review scope

Check `git status --short --untracked-files=all`. Use the comparison that matches the request:

| Requested scope | Evidence to inspect |
| --- | --- |
| PR or branch | Use the supplied base or confirmed PR target. Verify it resolves to a commit and compare its merge base with `HEAD` using `git diff <base>...HEAD`. If a PR is remote, verify the revisions you review match the requested PR. |
| Staged | Use `git diff --cached`. |
| Unstaged | Use `git diff`. Inspect relevant untracked files if the request includes them. |
| All local changes | Inspect the staged and unstaged diffs separately. Read relevant untracked files listed by status because Git diff does not include them. |

Record the comparison used. If the scope cannot be inferred, ask for the missing base or revision. If there is no change in the requested scope, report it before drawing conclusions. Avoid switching branches or staging files to obtain a comparison.

## Review against intent and behavior

1. **Check spec and scope.** Use the linked issue, user request, or relevant IDs in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md). Identify missing or incorrect acceptance behavior and material scope expansion. When intent is unavailable, state that limit and continue reviewing correctness.
2. **Trace correctness and regressions.** Read the changed code, affected callers, and tests. Follow the path that triggers a suspected failure and confirm its preconditions. Prioritize data integrity, authorization, races, transaction failures, and externally visible API regressions. Use focused tests when they can confirm a finding.
3. **Check repository boundaries.** Use [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md) and applicable ADRs for changed boundaries. Confirm responsibility and dependency direction from the code and Maven POMs. Report maintainability issues when they increase the risk or cost of a concrete change.

Use these FITORA checks when the change touches the corresponding path:

- **Module or dependency changes:** Check the affected POMs, imports, and adapter call path. Inspect the Maven Wrapper dependency tree when a transitive dependency is relevant. Use ArchUnit evidence for boundary violations and distinguish an allowed runtime call through a port from a compile-time dependency.

- **Agent runs and streaming:** Check access and admission before model or tool work. An overlapping turn must be rejected before streaming begins. Verify that successful terminal events follow committed outcomes and failure paths release capacity.
- **Provider and catalog:** Check retry and deadline ownership in Core, provider mapping in Infrastructure, and tool authorization independent of model intent. Verify catalog facts before they reach a client response.
- **Persistence and API:** Check the effect on existing data and callers. Look for database transactions held during provider calls, edits to applied migrations, and DTO changes that break existing clients.
- **Team ownership:** Flag any unintended modification to teammate-owned Fashion domain, cache, seed, or evaluation files listed in `.agents/rules/fitora-project-scope.md`.

## Report actionable findings

Lead with findings ordered by severity. For each finding, provide the changed file and line or symbol, a concrete failure scenario, the impact, and a focused correction. Cite the violated requirement or architecture rule when applicable. Report a finding once even if it affects more than one review category. Distinguish confirmed defects from unverified concerns.

If no actionable findings are confirmed, say so. End with the scope, checks actually run, and material gaps. Keep suggested refactors separate from defects.
