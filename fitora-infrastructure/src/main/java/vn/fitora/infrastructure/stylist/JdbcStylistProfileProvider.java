// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/stylist/JdbcStylistProfileProvider.java
package vn.fitora.infrastructure.stylist;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.stylist.StylistProfileProvider;

/** Chỉ đọc fashion.user_profiles và mô tả thành chữ cho prompt. */
public class JdbcStylistProfileProvider implements StylistProfileProvider {

    static final int MAX_STYLE_LENGTH = 200;

    private final JdbcTemplate jdbc;

    public JdbcStylistProfileProvider(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public String describe(UUID userId) {
        if (userId == null) {
            return null;
        }
        return jdbc.query("""
                SELECT gender, style_preference, height_cm, weight_kg, bust_cm, waist_cm, hip_cm
                FROM fashion.user_profiles
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new Row(
                        rs.getString("gender"),
                        rs.getString("style_preference"),
                        rs.getBigDecimal("height_cm"),
                        rs.getBigDecimal("weight_kg"),
                        rs.getBigDecimal("bust_cm"),
                        rs.getBigDecimal("waist_cm"),
                        rs.getBigDecimal("hip_cm")),
                userId).stream().findFirst().map(JdbcStylistProfileProvider::format).orElse(null);
    }

    @Override
    public Gender gender(UUID userId) {
        if (userId == null) {
            return null;
        }
        return jdbc.query("SELECT gender FROM fashion.user_profiles WHERE user_id = ?",
                (rs, rowNum) -> rs.getString("gender"), userId)
                .stream().filter(Objects::nonNull).findFirst().map(Gender::valueOf).orElse(null);
    }

    static String format(Row row) {
        List<String> lines = new ArrayList<>();
        if ("FEMALE".equals(row.gender())) {
            lines.add("Giới tính: Nữ");
        } else if ("MALE".equals(row.gender())) {
            lines.add("Giới tính: Nam");
        }
        String style = clean(row.style());
        if (!style.isEmpty()) {
            lines.add("Phong cách yêu thích: " + style);
        }
        add(lines, "Chiều cao", row.height(), "cm");
        add(lines, "Cân nặng", row.weight(), "kg");
        add(lines, "Vòng ngực", row.bust(), "cm");
        add(lines, "Vòng eo", row.waist(), "cm");
        add(lines, "Vòng hông", row.hip(), "cm");
        return lines.isEmpty() ? null : String.join("\n", lines);
    }

    /** Gộp xuống dòng, bỏ ngoặc nhọn, cắt ngắn để chữ tự do không phá prompt. */
    private static String clean(String text) {
        if (text == null) {
            return "";
        }
        String s = text.replaceAll("[{}]", "").replaceAll("\\s+", " ").strip();
        return s.length() <= MAX_STYLE_LENGTH ? s : s.substring(0, MAX_STYLE_LENGTH);
    }

    private static void add(List<String> lines, String label, BigDecimal value, String unit) {
        if (value != null) {
            lines.add(label + ": " + value.stripTrailingZeros().toPlainString() + " " + unit);
        }
    }

    record Row(String gender, String style, BigDecimal height, BigDecimal weight,
            BigDecimal bust, BigDecimal waist, BigDecimal hip) {
    }
}