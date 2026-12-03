// fitora-domain-fashion/src/main/java/vn/fitora/fashion/profile/ProfilePatch.java
package vn.fitora.fashion.profile;

import vn.fitora.fashion.catalog.Gender;

/** Trường không gửi (Set=false) giữ nguyên; gửi null thì xóa. */
public record ProfilePatch(boolean genderSet, Gender gender, boolean styleSet, String stylePreference) {

    public static final int MAX_STYLE_LENGTH = 200;

    public ProfilePatch {
        if (!genderSet && !styleSet) {
            throw new IllegalArgumentException("At least one profile field is required.");
        }
        if (!genderSet) {
            gender = null;
        } else if (gender == Gender.UNISEX) {
            throw new IllegalArgumentException("Gender must be FEMALE or MALE.");
        }
        if (!styleSet) {
            stylePreference = null;
        } else if (stylePreference != null) {
            String s = stylePreference.strip();
            if (s.isEmpty() || s.length() > MAX_STYLE_LENGTH) {
                throw new IllegalArgumentException("Style preference must be 1-200 characters.");
            }
            stylePreference = s;
        }
    }
}