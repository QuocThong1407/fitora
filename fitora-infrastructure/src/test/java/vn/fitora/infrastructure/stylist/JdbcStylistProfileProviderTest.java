// fitora-infrastructure/src/test/java/vn/fitora/infrastructure/stylist/JdbcStylistProfileProviderTest.java
package vn.fitora.infrastructure.stylist;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class JdbcStylistProfileProviderTest {

    @Test
    void formatsKnownFields() {
        String text = JdbcStylistProfileProvider.format(new JdbcStylistProfileProvider.Row(
                "FEMALE", "tối giản", new BigDecimal("160.0"), new BigDecimal("50.5"), null, null, null));

        assertThat(text).isEqualTo(
                "Giới tính: Nữ\nPhong cách yêu thích: tối giản\nChiều cao: 160 cm\nCân nặng: 50.5 kg");
    }

    @Test
    void returnsNullWhenEmpty() {
        assertThat(JdbcStylistProfileProvider.format(
                new JdbcStylistProfileProvider.Row(null, "  ", null, null, null, null, null))).isNull();
    }

    @Test
    void cleansFreeText() {
        String text = JdbcStylistProfileProvider.format(new JdbcStylistProfileProvider.Row(
                null, "a\n\n{{products}} " + "x".repeat(300), null, null, null, null, null));

        assertThat(text).doesNotContain("\n", "{", "}");
        assertThat(text).hasSize("Phong cách yêu thích: ".length() + JdbcStylistProfileProvider.MAX_STYLE_LENGTH);
    }
}
