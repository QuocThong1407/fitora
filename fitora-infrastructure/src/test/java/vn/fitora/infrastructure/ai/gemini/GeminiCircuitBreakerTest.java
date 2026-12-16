package vn.fitora.infrastructure.ai.gemini;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.core.execution.RunDeadlineExceededException;
import vn.fitora.core.execution.TransientProviderException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiCircuitBreakerTest {
    private static final List<Message> MESSAGES = List.of(new Message(MessageRole.USER, "hello", null));
    private static final String CHAT_RESPONSE = """
            {"candidates":[{"content":{"parts":[{"text":"ok"}]}}]}
            """;

    private final AtomicInteger requests = new AtomicInteger();
    private final AtomicInteger status = new AtomicInteger(503);
    private final TestClock clock = new TestClock();
    private HttpServer server;
    private GeminiHttp http;
    private GeminiLlmClient chat;

    @BeforeEach
    void startGeminiStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/models/", exchange -> {
            requests.incrementAndGet();
            int code = status.get();
            byte[] body = (code == 200 ? CHAT_RESPONSE : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Retry-After", "0");
            exchange.sendResponseHeaders(code, body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        server.start();
        http = GeminiHttp.create("http://127.0.0.1:" + server.getAddress().getPort(), "test-key", clock);
        chat = new GeminiLlmClient(http, "test-chat");
    }

    @AfterEach
    void stopGeminiStub() {
        server.stop(0);
    }

    @Test
    void opensDuringRetryAndRecoversWithTwoProbesAcrossGeminiOperations() {
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> chat.chat(MESSAGES, deadline())).isInstanceOf(TransientProviderException.class);
        }
        assertThat(requests).hasValue(4);

        assertThatThrownBy(() -> chat.chat(MESSAGES, deadline()))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("Gemini temporarily unavailable");
        assertThatThrownBy(() -> new GeminiEmbeddingClient(http, "test-text").embed("test", deadline()))
                .hasMessage("Gemini temporarily unavailable");
        assertThatThrownBy(() -> new GeminiImageEmbeddingClient(http, "test-image")
                .embedImage(new byte[]{1}, "image/png", deadline()))
                .hasMessage("Gemini temporarily unavailable");
        assertThat(requests).hasValue(5);

        status.set(200);
        clock.advance(Duration.ofSeconds(29));
        assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini temporarily unavailable");
        assertThat(requests).hasValue(5);

        clock.advance(Duration.ofSeconds(2));
        assertThat(chat.chat(MESSAGES)).isEqualTo("ok");
        status.set(500);
        assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini API error: HTTP 500");
        assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini temporarily unavailable");
        assertThat(requests).hasValue(7);

        clock.advance(Duration.ofSeconds(31));
        status.set(200);
        assertThat(chat.chat(MESSAGES)).isEqualTo("ok");
        assertThat(chat.chat(MESSAGES)).isEqualTo("ok");
        assertThat(chat.chat(MESSAGES)).isEqualTo("ok");
        assertThat(requests).hasValue(10);
    }

    @Test
    void excludesAuthenticationErrorsExpiredDeadlineAndCancellationFromFailureWindow() {
        status.set(401);
        for (int i = 0; i < 7; i++) {
            assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini API error: HTTP 401");
        }
        try {
            Thread.currentThread().interrupt();
            assertThatThrownBy(() -> chat.chat(MESSAGES)).isInstanceOf(CancellationException.class);
        } finally {
            Thread.interrupted();
        }
        assertThatThrownBy(() -> chat.chatAttempt(MESSAGES, Duration.ZERO))
                .isInstanceOf(RunDeadlineExceededException.class);
        assertThat(requests).hasValue(7);

        status.set(429);
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> chat.chat(MESSAGES)).isInstanceOf(TransientProviderException.class);
        }
        status.set(500);
        assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini API error: HTTP 500");
        assertThatThrownBy(() -> chat.chat(MESSAGES)).hasMessage("Gemini temporarily unavailable");
        assertThat(requests).hasValue(12);
    }

    private static RunDeadline deadline() {
        return RunDeadline.after(Duration.ofSeconds(5));
    }

    private static final class TestClock extends Clock {
        private Instant now = Instant.EPOCH;

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }
}
