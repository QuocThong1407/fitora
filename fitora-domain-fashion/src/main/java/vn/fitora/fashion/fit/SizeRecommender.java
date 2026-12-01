// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/SizeRecommender.java
package vn.fitora.fashion.fit;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Chọn size từ số đo và size chart. Không phụ thuộc Spring, không gọi LLM. */
public class SizeRecommender {

    static final double TOLERANCE_CM = 1.0;

    private record Measure(
            String name,
            Function<BodyMeasurements, Double> user,
            Function<SizeEntry, Double> chart) {
    }

    private static final List<Measure> MEASURES = List.of(
            new Measure("bust", BodyMeasurements::bustCm, SizeEntry::bust),
            new Measure("waist", BodyMeasurements::waistCm, SizeEntry::waist),
            new Measure("hip", BodyMeasurements::hipCm, SizeEntry::hip));

    public SizeRecommendation recommend(ProductSizeChart chart, BodyMeasurements body) {
        List<SizeEntry> sizes = chart.sizes();
        List<String> used = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        int best = -1;

        for (Measure m : MEASURES) {
            Double value = m.user().apply(body);
            if (value == null || sizes.stream().noneMatch(s -> m.chart().apply(s) != null)) {
                continue;
            }
            int idx = firstFit(sizes, m, value);
            used.add(m.name());
            if (idx < 0) {
                notes.add("Số đo " + m.name() + " " + value + " cm lớn hơn size lớn nhất của sản phẩm.");
                return new SizeRecommendation(SizeFitStatus.TOO_LARGE, null, List.copyOf(used), notes);
            }
            best = Math.max(best, idx);
        }

        if (used.isEmpty()) {
            return new SizeRecommendation(SizeFitStatus.NO_MEASUREMENTS, null, List.of(), List.of());
        }

        SizeEntry chosen = sizes.get(best);
        if (body.heightCm() != null && chosen.heightCm() != null && !chosen.heightCm().contains(body.heightCm())) {
            notes.add("Chiều cao " + body.heightCm() + " cm nằm ngoài khoảng "
                    + chosen.heightCm().min() + "-" + chosen.heightCm().max() + " cm của size " + chosen.size() + ".");
        }
        if (body.weightKg() != null && chosen.weightKg() != null && !chosen.weightKg().contains(body.weightKg())) {
            notes.add("Cân nặng " + body.weightKg() + " kg nằm ngoài khoảng "
                    + chosen.weightKg().min() + "-" + chosen.weightKg().max() + " kg của size " + chosen.size() + ".");
        }
        return new SizeRecommendation(SizeFitStatus.RECOMMENDED, chosen.size(), List.copyOf(used), notes);
    }

    private static int firstFit(List<SizeEntry> sizes, Measure m, double value) {
        for (int i = 0; i < sizes.size(); i++) {
            Double c = m.chart().apply(sizes.get(i));
            if (c != null && c >= value - TOLERANCE_CM) {
                return i;
            }
        }
        return -1;
    }
}