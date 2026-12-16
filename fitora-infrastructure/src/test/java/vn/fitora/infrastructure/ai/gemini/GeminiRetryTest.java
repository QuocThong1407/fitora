package vn.fitora.infrastructure.ai.gemini;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;
import vn.fitora.core.execution.RunDeadline;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiRetryTest {
    @Test void retriesActualHttpRequestOnceAndDoesNotRetryAuthenticationFailure() throws Exception {
        AtomicInteger count = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/models/test:generateContent", exchange -> {
            int n = count.incrementAndGet();
            int status = n == 1 ? 503 : n == 2 ? 200 : 401;
            byte[] body = (status == 200 ? "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"ok\"}]}}]}" : "{}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.sendResponseHeaders(status, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
        try {
            var client = new GeminiLlmClient(GeminiHttp.create("http://127.0.0.1:" + server.getAddress().getPort(), "test-key"), "test");
            var messages = List.of(new Message(MessageRole.USER, "hello", null));
            assertThat(client.chat(messages, RunDeadline.after(Duration.ofSeconds(5)))).isEqualTo("ok");
            assertThat(count).hasValue(2);
            assertThatThrownBy(() -> client.chat(messages, RunDeadline.after(Duration.ofSeconds(5))))
                    .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("test-key");
            assertThat(count).hasValue(3);
        } finally { server.stop(0); }
    }
}
