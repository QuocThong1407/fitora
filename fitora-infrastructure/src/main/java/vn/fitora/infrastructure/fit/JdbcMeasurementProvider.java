// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/fit/JdbcMeasurementProvider.java
package vn.fitora.infrastructure.fit;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.fit.BodyMeasurements;
import vn.fitora.fashion.fit.MeasurementProvider;

/** Chỉ đọc fashion.user_profiles. */
public class JdbcMeasurementProvider implements MeasurementProvider {

    private final JdbcTemplate jdbc;

    public JdbcMeasurementProvider(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<BodyMeasurements> find(UUID userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT height_cm, weight_kg, bust_cm, waist_cm, hip_cm
                FROM fashion.user_profiles
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new BodyMeasurements(
                        toDouble(rs.getBigDecimal("height_cm")),
                        toDouble(rs.getBigDecimal("weight_kg")),
                        toDouble(rs.getBigDecimal("bust_cm")),
                        toDouble(rs.getBigDecimal("waist_cm")),
                        toDouble(rs.getBigDecimal("hip_cm"))),
                userId).stream().findFirst();
    }

    private static Double toDouble(BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }
}