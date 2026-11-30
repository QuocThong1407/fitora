// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiHttp.java
package vn.fitora.infrastructure.ai;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

final class GeminiHttp {
    private static final MediaType JSON_UTF8 = new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8);
    private static final int MAX_ATTEMPTS = 5;

    private GeminiHttp() {
    }

    static RestClient create(String baseUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY is empty but fitora.llm.provider=gemini");
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("x-goog-api-key", apiKey)
                .build();
    }

    static String post(RestClient client, String path, String model, String jsonBody) {
        for (int attempt = 1;; attempt++) {
            try {
                return client.post()
                        .uri(path, model)
                        .contentType(JSON_UTF8)
                        .body(jsonBody)
                        .retrieve()
                        .body(String.class);
            } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                boolean retryable = status == 429 || status == 503;
                if (!retryable || attempt >= MAX_ATTEMPTS) {
                    throw new IllegalStateException("Gemini API error: HTTP " + status);
                }
                sleep((status == 429 ? 15_000L : 2_000L) * attempt);
            }
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting to retry Gemini call");
        }
    }
}