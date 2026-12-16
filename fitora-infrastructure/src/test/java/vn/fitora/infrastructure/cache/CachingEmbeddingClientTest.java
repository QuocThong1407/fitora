// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/cache/CachingEmbeddingClientTest.java
package vn.fitora.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.hazelcast.config.Config;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.fitora.core.provider.EmbeddingClient;

class CachingEmbeddingClientTest {
    private final AtomicInteger delegateCalls = new AtomicInteger();
    private HazelcastInstance hazelcast;
    private CachingEmbeddingClient client;

    private static float[] vectorFor(String text) {
        float[] v = new float[EmbeddingClient.DIMENSIONS];
        v[0] = text.length();
        return v;
    }

    @BeforeEach
    void setUp() {
        Config config = CacheConfiguration.buildConfig(60);
        config.addMapConfig(EmbeddingCacheConfiguration.mapConfig(60, 100));
        hazelcast = Hazelcast.newHazelcastInstance(config);
        client = new CachingEmbeddingClient(text -> {
            delegateCalls.incrementAndGet();
            return vectorFor(text);
        }, hazelcast.getMap(CachingEmbeddingClient.MAP_NAME), "test");
    }

    @AfterEach
    void tearDown() {
        if (hazelcast.getLifecycleService().isRunning()) {
            hazelcast.shutdown();
        }
    }

    @Test
    void sameTextIsServedFromCacheTheSecondTime() {
        assertThat(client.embed("ao thun trang")).isEqualTo(vectorFor("ao thun trang"));
        assertThat(client.embedAttempt("ao thun trang", Duration.ofSeconds(5))).isEqualTo(vectorFor("ao thun trang"));

        assertThat(delegateCalls.get()).isEqualTo(1);
        assertThat(client.counters().hits()).isEqualTo(1);
        assertThat(client.counters().misses()).isEqualTo(1);
    }

    @Test
    void differentTextIsADifferentCacheEntry() {
        client.embed("ao thun");
        client.embed("quan jean");

        assertThat(delegateCalls.get()).isEqualTo(2);
    }

    @Test
    void fallsBackToDelegateWhenHazelcastIsDown() {
        hazelcast.shutdown();

        assertThat(client.embed("ao thun")).isEqualTo(vectorFor("ao thun"));
        assertThat(client.embed("ao thun")).isEqualTo(vectorFor("ao thun"));

        assertThat(delegateCalls.get()).isEqualTo(2);
        assertThat(client.counters().errors()).isPositive();
    }

    @Test
    void delegateFailureIsNotCached() {
        AtomicInteger calls = new AtomicInteger();
        CachingEmbeddingClient flaky = new CachingEmbeddingClient(text -> {
            if (calls.incrementAndGet() == 1) {
                throw new IllegalStateException("upstream down");
            }
            return vectorFor(text);
        }, hazelcast.getMap(CachingEmbeddingClient.MAP_NAME), "flaky");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> flaky.embed("ao"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(flaky.embed("ao")).isEqualTo(vectorFor("ao"));
        assertThat(calls.get()).isEqualTo(2);
    }
}