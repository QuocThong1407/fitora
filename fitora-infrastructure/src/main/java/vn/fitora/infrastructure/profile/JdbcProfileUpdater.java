// fitora-infrastructure/src/main/java/vn/fitora/infrastructure/profile/JdbcProfileUpdater.java
package vn.fitora.infrastructure.profile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.profile.ProfilePatch;
import vn.fitora.fashion.profile.ProfileUpdater;

public final class JdbcProfileUpdater implements ProfileUpdater {

    private final JdbcTemplate jdbc;

    public JdbcProfileUpdater(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public ProfileView update(UUID userId, ProfilePatch patch) {
        List<String> columns = new ArrayList<>();
        List<Object> args = new ArrayList<>();
        if (patch.genderSet()) {
            columns.add("gender");
            args.add(patch.gender() == null ? null : patch.gender().name());
        }
        if (patch.styleSet()) {
            columns.add("style_preference");
            args.add(patch.stylePreference());
        }
        String names = String.join(", ", columns);
        String placeholders = String.join(", ",
                Collections.nCopies(columns.size(), "CAST(? AS text)"));
        String updates = String.join(", ",
                columns.stream().map(c -> c + " = EXCLUDED." + c).toList());
        String sql = "INSERT INTO fashion.user_profiles (user_id, " + names + ") SELECT id, " + placeholders
                + " FROM agent.users WHERE id = ? ON CONFLICT (user_id) DO UPDATE SET " + updates
                + ", updated_at = now() RETURNING gender, style_preference";
        args.add(userId);
        List<ProfileView> result = jdbc.query(sql, (rs, row) -> {
            String g = rs.getString("gender");
            return new ProfileView(g == null ? null : Gender.valueOf(g), rs.getString("style_preference"));
        }, args.toArray());
        if (result.isEmpty()) {
            throw new ProfileUserNotFoundException();
        }
        return result.getFirst();
    }
}