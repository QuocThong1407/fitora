// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/cache/CacheCounters.java
package vn.fitora.infrastructure.cache;

import java.util.concurrent.atomic.AtomicLong;

public final class CacheCounters {
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();

    void hit() {
        hits.incrementAndGet();
    }

    void miss() {
        misses.incrementAndGet();
    }

    void error() {
        errors.incrementAndGet();
    }

    public long hits() {
        return hits.get();
    }

    public long misses() {
        return misses.get();
    }

    public long errors() {
        return errors.get();
    }

    public double hitRate() {
        long h = hits.get();
        long total = h + misses.get();
        return total == 0 ? 0.0 : (double) h / total;
    }
}