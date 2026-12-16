// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/CachingEmbeddingClient.java
package vn.fitora.infrastructure.cache;

import com.hazelcast.map.IMap;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.function.Supplier;
import vn.fitora.core.provider.EmbeddingClient;

/**
 * Cache-aside decorator for embeddings. Any cache failure falls back to the
 * delegate.
 */
public final class CachingEmbeddingClient implements EmbeddingClient {
    public static final String MAP_NAME = "embeddings";
    private static final System.Logger LOGGER = System.getLogger(CachingEmbeddingClient.class.getName());
    private static final int LOG_EVERY = 50;

    private final EmbeddingClient delegate;
    private final IMap<String, float[]> cache;
    private final String keyPrefix;
    private final CacheCounters counters = new CacheCounters();

    public CachingEmbeddingClient(EmbeddingClient delegate, IMap<String, float[]> cache, String keyPrefix) {
        this.delegate = delegate;
        this.cache = cache;
        this.keyPrefix = keyPrefix;
    }

    public CacheCounters counters() {
        return counters;
    }

    @Override
    public float[] embed(String text) {
        return lookup(text, () -> delegate.embed(text));
    }

    @Override
    public float[] embedAttempt(String text, Duration timeout) {
        return lookup(text, () -> delegate.embedAttempt(text, timeout));
    }

    private float[] lookup(String text, Supplier<float[]> compute) {
        if (text == null) {
            return compute.get();
        }
        String key = keyPrefix + ":" + sha256(text.trim());
        float[] cached = read(key);
        if (cached != null) {
            counters.hit();
            logStats();
            return cached;
        }
        counters.miss();
        float[] vector = compute.get();
        write(key, vector);
        logStats();
        return vector;
    }

    private float[] read(String key) {
        try {
            return cache.get(key);
        } catch (RuntimeException e) {
            counters.error();
            return null;
        }
    }

    private void write(String key, float[] vector) {
        try {
            cache.set(key, vector);
        } catch (RuntimeException e) {
            counters.error();
        }
    }

    private void logStats() {
        long total = counters.hits() + counters.misses();
        if (total % LOG_EVERY == 0) {
            LOGGER.log(System.Logger.Level.INFO,
                    "embedding_cache hits={0} misses={1} errors={2} hitRate={3}",
                    counters.hits(), counters.misses(), counters.errors(),
                    String.format("%.2f", counters.hitRate()));
        }
    }

    private static String sha256(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}