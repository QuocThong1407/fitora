// fitora-domain-fashion/src/test/java/vn/fitora/fashion/fit/SizeRecommenderTest.java
package vn.fitora.fashion.fit;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SizeRecommenderTest {

    private final SizeRecommender recommender = new SizeRecommender();

    private static final ProductSizeChart SHIRT = new ProductSizeChart(UUID.randomUUID(), "Áo", "Áo sơ mi", List.of(
            new SizeEntry("M", 92.0, 76.0, 94.0, 72.0, null, new Range(165, 170), new Range(58, 65)),
            new SizeEntry("L", 96.0, 80.0, 98.0, 74.0, null, new Range(168, 174), new Range(63, 70))));

    private static final ProductSizeChart SKIRT = new ProductSizeChart(UUID.randomUUID(), "Váy", "Chân váy", List.of(
            new SizeEntry("S", null, 64.0, 88.0, 56.0, null, new Range(150, 157), new Range(42, 48)),
            new SizeEntry("M", null, 68.0, 92.0, 58.0, null, new Range(156, 162), new Range(48, 53))));

    @Test
    void takesLargestSizeAmongMeasurements() {
        // bust 90 -> M, waist 78 -> L (78-1=77 > 76), hip 94 -> M
        var r = recommender.recommend(SHIRT, new BodyMeasurements(168.0, 62.0, 90.0, 78.0, 94.0));

        assertThat(r.status()).isEqualTo(SizeFitStatus.RECOMMENDED);
        assertThat(r.size()).isEqualTo("L");
        assertThat(r.usedMeasurements()).containsExactly("bust", "waist", "hip");
    }

    @Test
    void toleranceAllowsOneCentimetre() {
        var r = recommender.recommend(SHIRT, new BodyMeasurements(null, null, 93.0, null, null));

        assertThat(r.size()).isEqualTo("M");
    }

    @Test
    void tooLargeWhenAboveBiggestSize() {
        var r = recommender.recommend(SHIRT, new BodyMeasurements(null, null, 120.0, null, null));

        assertThat(r.status()).isEqualTo(SizeFitStatus.TOO_LARGE);
        assertThat(r.size()).isNull();
        assertThat(r.notes()).isNotEmpty();
    }

    @Test
    void noMeasurementsWhenNothingUsable() {
        assertThat(recommender.recommend(SHIRT, new BodyMeasurements(170.0, 60.0, null, null, null)).status())
                .isEqualTo(SizeFitStatus.NO_MEASUREMENTS);
        // chân váy không có bust nên bust không dùng được
        assertThat(recommender.recommend(SKIRT, new BodyMeasurements(null, null, 84.0, null, null)).status())
                .isEqualTo(SizeFitStatus.NO_MEASUREMENTS);
    }

    @Test
    void skirtIgnoresBustButUsesWaistAndHip() {
        var r = recommender.recommend(SKIRT, new BodyMeasurements(null, null, 84.0, 66.0, 90.0));

        assertThat(r.size()).isEqualTo("M");
        assertThat(r.usedMeasurements()).containsExactly("waist", "hip");
    }

    @Test
    void heightOutsideRangeAddsNoteButKeepsSize() {
        var r = recommender.recommend(SHIRT, new BodyMeasurements(160.0, 62.0, 90.0, null, null));

        assertThat(r.size()).isEqualTo("M");
        assertThat(r.notes()).anyMatch(n -> n.contains("Chiều cao"));
    }
}