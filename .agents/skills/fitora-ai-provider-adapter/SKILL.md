---
name: fitora-ai-provider-adapter
description: Design or change FITORA LLM provider adapters and their Core contract. Use for provider or model integration, capability checks, tool-call mapping, provider errors and retries, or provider output in streamed agent turns.
---

# FITORA LLM Provider Adapters

Read the relevant LLM and execution requirements in [REQUIREMENTS.md](../../../docs/REQUIREMENTS.md) and the provider and run boundaries in [ARCHITECTURE.md](../../../docs/ARCHITECTURE.md). Inspect the current port, adapters, wiring, and dependency versions. Verify the specific Gemini model and API capabilities using the `gemini-api-docs` MCP server (or official provider documentation) before integrating them.

## Keep responsibilities at the correct boundary

- **Core** owns the provider-neutral request, result, and failure semantics. It owns the run deadline, retry eligibility, attempt budget, and tool permissions and validation. Express model differences as capabilities. Keep orchestration independent of provider identity.
- **Infrastructure** implements the port. It handles provider credentials, transport timeouts within the supplied remaining budget, the shared per-instance Resilience4j circuit breaker for Gemini calls, and mapping SDK/REST responses, tool calls, and failures into neutral outcomes. Disable SDK retries where possible. If an adapter must retry internally, account for those attempts within the Core budget and deadline. Never let an SDK default silently add a second retry policy. For retry changes, verify the actual outbound attempt count against a controlled provider response.
- **Bootstrap** binds configuration, selects the adapter and model, authenticates the API caller, and maps run events to the client stream. **Fashion** owns catalog rules and recommendation logic.

## Map provider behavior explicitly

Check the capabilities the workflow actually needs, such as tool calls or structured output. Surface unsupported capabilities before invoking the provider when they are known. Distinguish timeout, throttling, unavailability, invalid provider output, and configuration or authentication failures when that distinction affects Core decisions. Retry only eligible failures when the deadline and repeat safety permit it. Do not silently restart a run or replay tool calls or response content after partial delivery.

Treat provider tool calls as proposals. Core checks registration, permission, and inputs before invoking a tool and validates the result before passing it back. An adapter maps provider events without forwarding raw SDK chunks or tool arguments to the client. Stream product facts only after checking them against retrieved catalog records. Follow the existing run contract for terminal events. Announce successful completion only after persistence commits.

## Verify the changed boundary

Use a deterministic implementation of the same port for runtime tests. At the adapter boundary, use controlled responses or an HTTP stub to exercise relevant capability, mapping, timeout, and retry cases. For streaming changes, check that unvalidated content stays internal, post-admission failures have a terminal outcome when delivery is possible, and completion follows persistence. Report the scenarios verified and any live-provider behavior still unverified. Use live credentials or quota only within the authorized task.
