package vn.fitora.infrastructure.ai.mock;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.provider.LlmUsage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockLlmClientDelayTest {
    private static final List<Message> MESSAGES = List.of(new Message(MessageRole.USER, "hello", null));

    @Test
    void delaysResponseDeterministicallyAndRecordsUsage() {
        List<LlmUsage> recorded = new CopyOnWriteArrayList<>();
        MockLlmClient client = new MockLlmClient(recorded::add, 120L);

        long startNanos = System.nanoTime();
        String reply = client.chat(MESSAGES);
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        assertThat(reply).isEqualTo("[mock] hello");
        assertThat(elapsedMs).isGreaterThanOrEqualTo(100L);
        assertThat(recorded).hasSize(1);
        assertThat(recorded.getFirst().provider()).isEqualTo("mock");
    }

    @Test
    void interruptionThrowsCancellationAndPreservesInterruptFlag() {
        MockLlmClient client = new MockLlmClient(null, 5_000L);
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> client.chat(MESSAGES))
                    .isInstanceOf(CancellationException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
