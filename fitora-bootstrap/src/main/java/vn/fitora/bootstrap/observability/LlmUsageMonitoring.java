package vn.fitora.bootstrap.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import vn.fitora.core.provider.LlmUsage;
import vn.fitora.core.provider.LlmUsageObserver;

/**
 * Records low-cardinality LLM call, token, and estimated cost metrics without logging prompts or responses.
 */
@Component
public final class LlmUsageMonitoring implements LlmUsageObserver {
    private static final System.Logger LOG = System.getLogger(LlmUsageMonitoring.class.getName());
    private static final double ONE_MILLION = 1_000_000.0;

    private final MeterRegistry registry;
    private final double inputPerMillionUsd;
    private final double outputPerMillionUsd;
    private final double cachedInputPerMillionUsd;

    public LlmUsageMonitoring(
            MeterRegistry registry,
            @Value("${fitora.llm.pricing.input-per-million-usd:0.10}") double inputPerMillionUsd,
            @Value("${fitora.llm.pricing.output-per-million-usd:0.40}") double outputPerMillionUsd,
            @Value("${fitora.llm.pricing.cached-input-per-million-usd:0.025}") double cachedInputPerMillionUsd) {
        this.registry = registry;
        this.inputPerMillionUsd = Math.max(0.0, inputPerMillionUsd);
        this.outputPerMillionUsd = Math.max(0.0, outputPerMillionUsd);
        this.cachedInputPerMillionUsd = Math.max(0.0, cachedInputPerMillionUsd);
    }

    @Override
    public void record(LlmUsage usage) {
        if (usage == null) {
            return;
        }
        String provider = usage.provider();
        String model = usage.model();
        String operation = usage.operation();

        registry.counter("fitora.llm.calls",
                "provider", provider, "model", model, "operation", operation).increment();

        incrementTokens(provider, model, operation, "input", usage.inputTokens());
        incrementTokens(provider, model, operation, "output", usage.outputTokens());
        incrementTokens(provider, model, operation, "thought", usage.thoughtTokens());
        incrementTokens(provider, model, operation, "cached_input", usage.cachedInputTokens());

        double estimatedCostUsd = estimateCostUsd(usage);
        Counter costCounter = registry.counter("fitora.llm.estimated.cost.usd",
                "provider", provider, "model", model, "operation", operation);
        if (estimatedCostUsd > 0.0) {
            costCounter.increment(estimatedCostUsd);
        }

        LOG.log(System.Logger.Level.INFO,
                "llm_usage provider={0} model={1} operation={2} inputTokens={3} outputTokens={4} "
                        + "thoughtTokens={5} cachedInputTokens={6} estimatedCostUsd={7}",
                provider, model, operation,
                usage.inputTokens(), usage.outputTokens(), usage.thoughtTokens(), usage.cachedInputTokens(),
                String.format(Locale.ROOT, "%.8f", estimatedCostUsd));
    }

    private void incrementTokens(String provider, String model, String operation, String type, long count) {
        if (count > 0L) {
            registry.counter("fitora.llm.tokens",
                    "provider", provider, "model", model, "operation", operation, "type", type)
                    .increment(count);
        }
    }

    double estimateCostUsd(LlmUsage usage) {
        if ("mock".equals(usage.provider())) {
            return 0.0;
        }
        long nonCachedInput = Math.max(0L, usage.inputTokens() - usage.cachedInputTokens());
        long billableOutput = usage.outputTokens() + usage.thoughtTokens();
        return (nonCachedInput * inputPerMillionUsd
                + usage.cachedInputTokens() * cachedInputPerMillionUsd
                + billableOutput * outputPerMillionUsd) / ONE_MILLION;
    }
}
