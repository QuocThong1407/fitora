package vn.fitora.core.provider;

/**
 * Provider-neutral token usage metadata reported by a single LLM invocation.
 */
public record LlmUsage(
        String provider,
        String model,
        String operation,
        long inputTokens,
        long outputTokens,
        long thoughtTokens,
        long cachedInputTokens,
        long totalTokens) {

    public LlmUsage {
        provider = (provider == null || provider.isBlank()) ? "unknown" : provider;
        model = (model == null || model.isBlank()) ? "unknown" : model;
        operation = (operation == null || operation.isBlank()) ? "chat" : operation;
        inputTokens = Math.max(0L, inputTokens);
        outputTokens = Math.max(0L, outputTokens);
        thoughtTokens = Math.max(0L, thoughtTokens);
        cachedInputTokens = Math.max(0L, cachedInputTokens);
        if (totalTokens <= 0L) {
            totalTokens = inputTokens + outputTokens + thoughtTokens;
        }
    }
}
