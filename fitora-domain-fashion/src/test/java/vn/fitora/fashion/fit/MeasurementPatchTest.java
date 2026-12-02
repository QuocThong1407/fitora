package vn.fitora.fashion.fit;

import java.math.BigDecimal;
import java.util.EnumMap;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MeasurementPatchTest {
    @Test void acceptsNullToClearAndOneDecimalAtTheBoundary() {
        var fields = new EnumMap<MeasurementPatch.Field, BigDecimal>(MeasurementPatch.Field.class);
        fields.put(MeasurementPatch.Field.HEIGHT_CM, new BigDecimal("9999.9"));
        fields.put(MeasurementPatch.Field.WAIST_CM, null);
        var patch = new MeasurementPatch(fields);
        assertThat(patch.values()).containsEntry(MeasurementPatch.Field.WAIST_CM, null)
                .doesNotContainKey(MeasurementPatch.Field.WEIGHT_KG);
    }

    @Test void rejectsEmptyZeroExcessOrExcessPrecision() {
        for (String number : new String[] { "0", "-1", "10000", "1.23" }) {
            var fields = new EnumMap<MeasurementPatch.Field, BigDecimal>(MeasurementPatch.Field.class);
            fields.put(MeasurementPatch.Field.HEIGHT_CM, new BigDecimal(number));
            assertThatThrownBy(() -> new MeasurementPatch(fields)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new MeasurementPatch(new EnumMap<>(MeasurementPatch.Field.class)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
