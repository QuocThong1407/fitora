// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/mock/MockLlmClient.java
package vn.fitora.infrastructure.ai.mock;

import java.util.List;
import java.util.concurrent.CancellationException;
import vn.fitora.core.provider.LlmClient;
import vn.fitora.core.provider.LlmUsage;
import vn.fitora.core.provider.LlmUsageObserver;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

public class MockLlmClient implements LlmClient {
    private static final System.Logger LOG = System.getLogger(MockLlmClient.class.getName());
    private final LlmUsageObserver usageObserver;
    private final long delayMs;

    public MockLlmClient() {
        this(LlmUsageObserver.NOOP, 0L);
    }

    public MockLlmClient(LlmUsageObserver usageObserver) {
        this(usageObserver, 0L);
    }

    public MockLlmClient(LlmUsageObserver usageObserver, long delayMs) {
        this.usageObserver = usageObserver == null ? LlmUsageObserver.NOOP : usageObserver;
        this.delayMs = Math.max(0L, delayMs);
    }

    @Override
    public String chat(List<Message> messages) {
        if (delayMs > 0L) {
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException("Mock LLM call interrupted");
            }
        }
        boolean stylistPrompt = messages.stream().anyMatch(m -> m.role() == MessageRole.SYSTEM
                && m.content().contains("Bạn là Fitora Stylist"));
        String reply;
        if (stylistPrompt) {
            reply = "{\"message\":\"Đây là câu trả lời giả lập; chưa có gợi ý sản phẩm.\",\"outfit\":[]}";
        } else {
            String last = messages.stream()
                    .filter(m -> m.role() == MessageRole.USER)
                    .reduce((a, b) -> b)
                    .map(Message::content)
                    .orElse("");
            reply = "[mock] " + last;
        }
        recordEstimatedUsage(messages, reply);
        return reply;
    }

    private void recordEstimatedUsage(List<Message> messages, String reply) {
        long inputChars = 0L;
        for (Message message : messages) {
            if (message.content() != null) {
                inputChars += message.content().length();
            }
        }
        long inputTokens = Math.max(1L, inputChars / 4L);
        long outputTokens = Math.max(1L, reply.length() / 4L);
        try {
            usageObserver.record(new LlmUsage("mock", "mock", "chat",
                    inputTokens, outputTokens, 0L, 0L, inputTokens + outputTokens));
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "LLM usage observation failed ({0}).",
                    e.getClass().getSimpleName());
        }
    }
}
