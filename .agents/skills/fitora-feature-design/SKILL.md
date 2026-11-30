---
name: fitora-feature-design
description: Design a new FITORA feature or a change to an API, runtime, or persistence contract. Use before implementation when behavior, module ownership, or acceptance criteria need to be defined.
---

# FITORA Feature Design

Use [AGENTS.md](../../../AGENTS.md) for the task workflow. Read the affected requirements in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md) and the corresponding boundaries in [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md). Inspect the affected code so the design distinguishes existing behavior from proposed work.

## Define the slice

1. Identify the actor, requested outcome, scope, and relevant requirement IDs. Write a representative success case and the failures or boundary values that could change the design.
2. Identify the module that owns the behavior and trace the call path from the entry point through the use case, ports, and adapters. Identify the data owner and any contract changes. Add an interface when it protects a real dependency boundary or variation.
3. Specify the externally observable result and any required consistency rules. For an Agent turn, address admission, conversation ownership, state changes, tool permissions, and terminal stream behavior when affected. Preserve the confirmed streaming and conversation-busy decisions.
4. Propose the smallest implementable slice and how to verify it. If a decision changes client behavior, persistence consistency, or a module boundary and the requirements leave it open, state the alternatives and ask for that decision before proceeding with dependent work.

Return a design with scope, flow and ownership, contract changes, acceptance cases, and open decisions. When the request is design-only, deliver the design without editing implementation.

## Design stress test

Use this mode when the user asks to challenge a FITORA design or when multiple unresolved decisions depend on each other and materially affect the proposed slice. Read [grilling](../grilling/SKILL.md) for the interview workflow. For a single material decision, ask it directly using the normal design workflow.

Use confirmed requirements and accepted ADRs as inputs. Revisit them only when the task proposes a change or new evidence exposes a conflict. Focus questions on observable behavior, contracts, consistency, access rules, or module ownership. For example, settle whether a run continues after a client disconnect before asking what result the client can retrieve or when the conversation slot is released.

Fold confirmed decisions into the design and its acceptance cases. Keep open decisions visible and pause only the work that depends on them.
