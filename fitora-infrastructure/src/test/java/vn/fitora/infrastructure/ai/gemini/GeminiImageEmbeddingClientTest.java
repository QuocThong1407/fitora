// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/ai/gemini/GeminiImageEmbeddingClientTest.java
package vn.fitora.infrastructure.ai.gemini;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import vn.fitora.core.provider.EmbeddingClient;
import vn.fitora.core.execution.RunDeadline;
import vn.fitora.infrastructure.ai.mock.MockImageEmbedder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeminiImageEmbeddingClientTest {

    @Test
    void sendsInlineImageAndReturnsUnitVector() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/models/test:embedContent", exchange -> {
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            StringBuilder values = new StringBuilder();
            for (int i = 0; i < EmbeddingClient.DIMENSIONS; i++) {
                if (i > 0)
                    values.append(',');
                values.append("2.0");
            }
            byte[] body = ("{\"embedding\":{\"values\":[" + values + "]}}").getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (var out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        try {
            var client = new GeminiImageEmbeddingClient(
                    GeminiHttp.create("http://127.0.0.1:" + server.getAddress().getPort(), "test-key"), "test");

            float[] v = client.embedImage(new byte[] { 1, 2, 3 }, "image/png",
                    RunDeadline.after(Duration.ofSeconds(5)));

            assertThat(v).hasSize(EmbeddingClient.DIMENSIONS);
            double sum = 0;
            for (float x : v)
                sum += x * x;
            assertThat(sum).isBetween(0.999, 1.001);
            assertThat(received.get()).contains("inline_data").contains("image/png")
                    .contains("AQID").contains("768");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void rejectsEmptyImageAndMissingMime() {
        var client = new GeminiImageEmbeddingClient(GeminiHttp.create("http://127.0.0.1:1", "k"), "test");
        assertThatThrownBy(() -> client.embedImage(new byte[0], "image/png", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.embedImage(new byte[] { 1 }, " ", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mockIsDeterministic() {
        var mock = new MockImageEmbedder();
        assertThat(mock.embedImage(new byte[] { 1, 2 }, "image/png", null))
                .containsExactly(mock.embedImage(new byte[] { 1, 2 }, "image/png", null));
    }
}