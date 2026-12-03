// fitora-domain-fashion/src/main/java/vn/fitora/fashion/profile/ProfileUpdater.java
package vn.fitora.fashion.profile;

import java.util.UUID;
import vn.fitora.fashion.catalog.Gender;

/**
 * Cập nhật giới tính và phong cách của user đã tồn tại; phải giữ nguyên trường
 * không gửi.
 */
public interface ProfileUpdater {

    ProfileView update(UUID userId, ProfilePatch patch);

    record ProfileView(Gender gender, String stylePreference) {
    }

    /** User không có trong agent.users. */
    final class ProfileUserNotFoundException extends RuntimeException {
        public ProfileUserNotFoundException() {
            super("User not found.");
        }
    }
}