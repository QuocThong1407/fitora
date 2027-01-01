package vn.fitora.core.provider;

/**
 * Observes token usage metadata emitted by LLM providers without leaking prompts or payloads.
 */
@FunctionalInterface
public interface LlmUsageObserver {
    LlmUsageObserver NOOP = usage -> { };

    void record(LlmUsage usage);
}
