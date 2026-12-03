// fitora-domain-fashion/src/main/java/vn/fitora/fashion/stylist/GenderOverride.java
package vn.fitora.fashion.stylist;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import vn.fitora.fashion.catalog.Gender;

/**
 * Đọc từ chat: khách mặc đồ giới khác, hoặc mua cho người khác (tiếng Việt có
 * dấu).
 */
final class GenderOverride {

    /**
     * gender = giới dùng để lọc (null: không lọc); forOther = mua cho người khác.
     */
    record Decision(Gender gender, boolean forOther) {
    }

    private static final String COUNT = "(?!\\s*(?:món|cái|bộ|chiếc|đôi|người|ngày|tuần|lần)(?!\\p{L}))";
    private static final String PAIR = "(?!(?:\\s*(?:và|,|/)\\s*|\\s+)(?:bố|ba|cha|mẹ|má|chồng|vợ)(?!\\p{L}))";

    private static final Pattern RECIPIENT = compile(
            "(?<!\\p{L})(?:cho|tặng)\\s+(?:(?<m>chồng|ông xã|bạn trai|em trai|anh trai|con trai|bố|cha|ba)"
                    + "|(?<f>vợ|bà xã|bạn gái|em gái|chị gái|con gái|mẹ|má))(?!\\p{L})" + COUNT + PAIR);

    private static final Pattern SELF = compile(
            "(?:(?:mặc|diện)\\s+(?:được\\s+)?(?:cả\\s+)?(?:đồ|áo|quần|form)\\s+(?<g1>nam|nữ)(?!\\p{L})"
                    + "|(?<!\\p{L})(?:đồ|áo|quần)\\s+(?<g2>nam|nữ)\\s+(?:cũng\\s+)?(?:được|ok|okay|oke|thoải mái)(?!\\p{L})"
                    + "|(?<!\\p{L})form\\s+(?<g3>nam|nữ)(?!\\p{L}))");

    private GenderOverride() {
    }

    /** Tin người dùng xếp từ cũ đến mới; tin mới nhất có khớp thì thắng. */
    static Decision resolve(List<String> userMessages, Gender profileGender) {
        for (int i = userMessages.size() - 1; i >= 0; i--) {
            String text = normalize(userMessages.get(i));

            Matcher r = RECIPIENT.matcher(text);
            Gender recipient = null;
            while (r.find()) {
                recipient = r.group("m") != null ? Gender.MALE : Gender.FEMALE;
            }
            if (recipient != null) {
                return new Decision(recipient, true);
            }
            if (text.contains("unisex")) {
                return new Decision(null, false);
            }
            Matcher s = SELF.matcher(text);
            if (s.find()) {
                String g = s.group("g1") != null ? s.group("g1")
                        : s.group("g2") != null ? s.group("g2") : s.group("g3");
                Gender mentioned = "nam".equals(g) ? Gender.MALE : Gender.FEMALE;
                return mentioned == profileGender ? new Decision(profileGender, false) : new Decision(null, false);
            }
        }
        return new Decision(profileGender, false);
    }

    private static String normalize(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
    }
}