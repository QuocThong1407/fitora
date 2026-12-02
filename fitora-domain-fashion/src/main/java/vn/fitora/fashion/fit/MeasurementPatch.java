package vn.fitora.fashion.fit;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/** Fields absent from the map are unchanged; null values clear the field. */
public record MeasurementPatch(Map<Field, BigDecimal> values) {
    private static final BigDecimal MAX = new BigDecimal("9999.9");
    public enum Field { HEIGHT_CM, WEIGHT_KG, BUST_CM, WAIST_CM, HIP_CM }

    public MeasurementPatch {
        Objects.requireNonNull(values);
        if (values.isEmpty()) throw new IllegalArgumentException("At least one measurement is required.");
        EnumMap<Field, BigDecimal> copy = new EnumMap<>(Field.class);
        for (var entry : values.entrySet()) {
            Objects.requireNonNull(entry.getKey());
            BigDecimal value = entry.getValue();
            if (value != null && (value.signum() <= 0 || value.compareTo(MAX) > 0 || value.scale() > 1)) {
                throw new IllegalArgumentException("Measurements must be greater than zero, at most 9999.9, and have at most one decimal place.");
            }
            copy.put(entry.getKey(), value);
        }
        values = Collections.unmodifiableMap(copy);
    }
}
