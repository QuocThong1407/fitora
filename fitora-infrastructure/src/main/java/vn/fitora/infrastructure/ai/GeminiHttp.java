// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/GeminiHttp.java
package vn.fitora.infrastructure.ai;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import vn.fitora.core.TransientProviderException;

final class GeminiHttp {
    private static final MediaType JSON_UTF8 = new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    private GeminiHttp() {
    }

    static RestClient create(String baseUrl, String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY is empty but fitora.llm.provider=gemini");
        }
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HTTP);
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .defaultHeader("x-goog-api-key", apiKey)
                .build();
    }

    static String post(RestClient client, String path, String model, String jsonBody) {
        return post(client, path, model, jsonBody, Duration.ofSeconds(30));
    }

    static String post(RestClient client, String path, String model, String jsonBody, Duration remaining) {
        Duration timeout = remaining.compareTo(Duration.ofSeconds(30)) < 0 ? remaining : Duration.ofSeconds(30);
        if (timeout.isZero() || timeout.isNegative()) throw new vn.fitora.core.RunDeadlineExceededException();
        // Each attempt gets its own request factory; concurrent runs never mutate shared timeouts.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HTTP);
        factory.setReadTimeout(timeout);
        try {
                return client.mutate().requestFactory(factory).build().post()
                        .uri(path, model)
                        .contentType(JSON_UTF8)
                        .body(jsonBody)
                        .retrieve()
                        .body(String.class);
        } catch (RestClientResponseException e) {
                int status = e.getStatusCode().value();
                if (status == 429 || status == 503) throw new TransientProviderException("Provider temporarily unavailable", retryAfter(e));
                throw new IllegalStateException("Gemini API error: HTTP " + status);
        } catch (ResourceAccessException e) {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("Provider call interrupted");
            throw new TransientProviderException("Provider connection unavailable", Duration.ofMillis(250));
        }
    }

    private static Duration retryAfter(RestClientResponseException ex) {
        String value = ex.getResponseHeaders() == null ? null : ex.getResponseHeaders().getFirst("Retry-After");
        if (value == null) return Duration.ofMillis(250);
        try {
            long seconds = Long.parseLong(value.trim());
            return Duration.ofSeconds(Math.max(0, seconds));
        } catch (NumberFormatException ignored) { }
        try {
            Duration delay = Duration.between(java.time.Instant.now(), java.time.ZonedDateTime.parse(value,
                    java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
            return delay.isNegative() ? Duration.ZERO : delay;
        } catch (java.time.format.DateTimeParseException ignored) { return Duration.ofMillis(250); }
    }
}
