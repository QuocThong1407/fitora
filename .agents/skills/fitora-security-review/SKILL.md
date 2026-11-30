---
name: fitora-security-review
description: Perform a focused defensive security review of FITORA access control, agent tool execution, streamed responses, or sensitive data handling. Use for a security-specific review of a workflow, including relevant code outside the diff.
---

# FITORA Security Review

Review in read-only mode. Identify the workflow and trust boundaries from [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md) and the relevant FR and NFR items in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md). Use [AGENTS.md](../../../AGENTS.md) for review and verification rules. Trace the relevant code and tests from the entry point to persistence, tool execution, or the client response.

Check the boundaries affected by the workflow:

- **Identity and ownership:** Derive identity from authentication. Verify ownership on conversation and run access and check denial before model or tool execution. Confirm that conversation context stays isolated, including between conversations of the same user.
- **Model and tools:** Treat model output as untrusted. Verify permission and validation before execution. Check that tool results are validated and that execution respects the configured call limits and deadline.
- **Streaming and diagnostics:** Check which events cross the client boundary, including failure events after admission. Verify that unvalidated provider output, credentials, and private conversation data do not leak through client responses, logs, or traces. Review data access and external requests where the workflow reaches those boundaries.

Report confirmed findings by severity with a file and line or symbol, the affected boundary, preconditions, impact, and a defensive correction. Distinguish unverified concerns and coverage gaps. Use code inspection and existing defensive tests as evidence. Keep live systems and real user data outside the review.
