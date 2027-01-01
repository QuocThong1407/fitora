// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/ai/gemini/GeminiHttp.java
package vn.fitora.infrastructure.ai.gemini;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CancellationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.ResourceAccessException;
import vn.fitora.core.execution.RunDeadlineExceededException;
import vn.fitora.core.execution.TransientProviderException;

final class GeminiHttp {
    private static final Logger LOG = LoggerFactory.getLogger(GeminiHttp.class);
    private static final MediaType JSON_UTF8 = new MediaType(MediaType.APPLICATION_JSON, StandardCharsets.UTF_8);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private static final Duration MAX_REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final RestClient client;
    private final CircuitBreaker breaker;

    private GeminiHttp(RestClient client, CircuitBreaker breaker) {
        this.client = client;
        this.breaker = breaker;
    }

    static GeminiHttp create(String baseUrl, String apiKey) {
        return create(baseUrl, apiKey, Clock.systemUTC());
    }

    static GeminiHttp create(String baseUrl, String apiKey, Clock clock) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException("GEMINI_API_KEY is empty but fitora.llm.provider=gemini");
        }
        RestClient client = RestClient.builder()
                .baseUrl(baseUrl)
                .defaultHeader("x-goog-api-key", apiKey)
                .build();
        CircuitBreaker breaker = CircuitBreaker.of("gemini", CircuitBreakerConfig.custom()
                .slidingWindowSize(10)
                .minimumNumberOfCalls(5)
                .failureRateThreshold(50)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(2)
                .ignoreException(GeminiHttp::ignoreForBreaker)
                .clock(clock)
                .build());
        breaker.getEventPublisher().onStateTransition(event ->
                LOG.info("Gemini circuit breaker changed state: {}", event.getStateTransition()));
        return new GeminiHttp(client, breaker);
    }

    CircuitBreaker circuitBreaker() {
        return breaker;
    }

    String post(String path, String model, String jsonBody, Duration remaining) {
        Duration timeout = remaining.compareTo(MAX_REQUEST_TIMEOUT) < 0 ? remaining : MAX_REQUEST_TIMEOUT;
        if (timeout.isZero() || timeout.isNegative()) throw new RunDeadlineExceededException();
        if (Thread.currentThread().isInterrupted()) throw new CancellationException("Provider call interrupted");
        // Each attempt gets its own request factory; concurrent runs never mutate shared timeouts.
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HTTP);
        factory.setReadTimeout(timeout);
        try {
            return breaker.executeSupplier(() -> client.mutate().requestFactory(factory).build().post()
                    .uri(path, model)
                    .contentType(JSON_UTF8)
                    .body(jsonBody)
                    .retrieve()
                    .body(String.class));
        } catch (CallNotPermittedException e) {
            throw new IllegalStateException("Gemini temporarily unavailable");
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 429 || status == 503) {
                throw new TransientProviderException("Provider temporarily unavailable", retryAfter(e));
            }
            throw new IllegalStateException("Gemini API error: HTTP " + status);
        } catch (ResourceAccessException e) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException("Provider call interrupted");
            throw new TransientProviderException("Provider connection unavailable", Duration.ofMillis(250));
        }
    }

    private static boolean ignoreForBreaker(Throwable error) {
        if (error instanceof RestClientResponseException response) {
            return response.getStatusCode().value() != 429 && !response.getStatusCode().is5xxServerError();
        }
        return !(error instanceof ResourceAccessException) || Thread.currentThread().isInterrupted();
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
