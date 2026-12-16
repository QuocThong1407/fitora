// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/cache/ClusterJoinTest.java
package vn.fitora.infrastructure.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import vn.fitora.core.provider.EmbeddingClient;

class ClusterJoinTest {
    private static final List<String> MEMBERS = List.of("127.0.0.1:5801", "127.0.0.1:5802");
    private HazelcastInstance nodeA;
    private HazelcastInstance nodeB;

    @BeforeEach
    void setUp() {
        nodeA = Hazelcast.newHazelcastInstance(CacheConfiguration.buildConfig(60, MEMBERS, 5801));
        nodeB = Hazelcast.newHazelcastInstance(CacheConfiguration.buildConfig(60, MEMBERS, 5802));
    }

    @AfterEach
    void tearDown() {
        nodeA.shutdown();
        nodeB.shutdown();
    }

    @Test
    void twoNodesFormOneCluster() {
        assertThat(nodeA.getCluster().getMembers()).hasSize(2);
        assertThat(nodeB.getCluster().getMembers()).hasSize(2);
    }

    @Test
    void nodeBReadsEmbeddingCachedByNodeA() {
        AtomicInteger callsA = new AtomicInteger();
        AtomicInteger callsB = new AtomicInteger();
        float[] vector = new float[EmbeddingClient.DIMENSIONS];
        vector[0] = 1f;
        EmbeddingClient a = new CachingEmbeddingClient(text -> {
            callsA.incrementAndGet();
            return vector;
        }, nodeA.getMap(CachingEmbeddingClient.MAP_NAME), "test");
        EmbeddingClient b = new CachingEmbeddingClient(text -> {
            callsB.incrementAndGet();
            return vector;
        }, nodeB.getMap(CachingEmbeddingClient.MAP_NAME), "test");

        a.embed("ao thun trang");
        assertThat(b.embed("ao thun trang")).isEqualTo(vector);

        assertThat(callsA.get()).isEqualTo(1);
        assertThat(callsB.get()).isZero();
    }

    @Test
    void parseMembersHandlesEmptyAndSpaces() {
        assertThat(CacheConfiguration.parseMembers(null)).isEmpty();
        assertThat(CacheConfiguration.parseMembers("  ")).isEmpty();
        assertThat(CacheConfiguration.parseMembers("backend-a:5701, backend-b:5701"))
                .containsExactly("backend-a:5701", "backend-b:5701");
    }
}