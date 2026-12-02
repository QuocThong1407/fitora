package vn.fitora.infrastructure.fit;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.fit.BodyMeasurements;
import vn.fitora.fashion.fit.MeasurementPatch;
import vn.fitora.fashion.fit.MeasurementUpdater;
import vn.fitora.fashion.fit.MeasurementUserNotFoundException;

public final class JdbcMeasurementUpdater implements MeasurementUpdater {
    private final JdbcTemplate jdbc;

    public JdbcMeasurementUpdater(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public BodyMeasurements update(UUID userId, MeasurementPatch patch) {
        List<String> columns = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        for (var entry : patch.values().entrySet()) {
            columns.add(column(entry.getKey()));
            args.add(entry.getValue());
        }
        String names = String.join(", ", columns);
        String placeholders = String.join(", ", java.util.Collections.nCopies(columns.size(), "?"));
        String updates = columns.stream().map(c -> c + " = EXCLUDED." + c)
                .collect(java.util.stream.Collectors.joining(", "));
        String sql = "INSERT INTO fashion.user_profiles (user_id, " + names + ") SELECT id, " + placeholders
                + " FROM agent.users WHERE id = ? ON CONFLICT (user_id) DO UPDATE SET " + updates
                + ", updated_at = now() RETURNING height_cm, weight_kg, bust_cm, waist_cm, hip_cm";
        args.add(userId);
        List<BodyMeasurements> result = jdbc.query(sql, (rs, row) -> new BodyMeasurements(
                number(rs.getBigDecimal("height_cm")), number(rs.getBigDecimal("weight_kg")),
                number(rs.getBigDecimal("bust_cm")), number(rs.getBigDecimal("waist_cm")),
                number(rs.getBigDecimal("hip_cm"))), args.toArray());
        if (result.isEmpty()) throw new MeasurementUserNotFoundException();
        return result.getFirst();
    }

    private static String column(MeasurementPatch.Field field) {
        return switch (field) {
            case HEIGHT_CM -> "height_cm";
            case WEIGHT_KG -> "weight_kg";
            case BUST_CM -> "bust_cm";
            case WAIST_CM -> "waist_cm";
            case HIP_CM -> "hip_cm";
        };
    }

    private static Double number(java.math.BigDecimal value) { return value == null ? null : value.doubleValue(); }
}
