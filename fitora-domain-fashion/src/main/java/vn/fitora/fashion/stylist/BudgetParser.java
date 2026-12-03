// fitora-domain-fashion/src/main/java/vn/fitora/fashion/stylist/BudgetParser.java
package vn.fitora.fashion.stylist;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Đọc ngân sách tối đa (VND) từ câu chat tiếng Việt có dấu. */
final class BudgetParser {

    private static final Map<String, Integer> WORDS = Map.ofEntries(
            Map.entry("một", 1), Map.entry("mốt", 1), Map.entry("hai", 2), Map.entry("ba", 3),
            Map.entry("bốn", 4), Map.entry("tư", 4), Map.entry("năm", 5), Map.entry("lăm", 5),
            Map.entry("sáu", 6), Map.entry("bảy", 7), Map.entry("bẩy", 7), Map.entry("tám", 8),
            Map.entry("chín", 9), Map.entry("mười", 10));

    private static final String W = "(?:một|hai|ba|bốn|tư|năm|sáu|bảy|bẩy|tám|chín)(?!\\p{L})";
    private static final String K = "(?:k|nghìn|ngàn)(?!\\p{L})";
    private static final String MILLION_UNIT = "(?:triệu|tr)(?!\\p{L})";
    private static final String NOT_COUNT = "(?!\\s*(?:món|cái|bộ|chiếc|đôi|người|nay)(?!\\p{L}))";

    private static final Pattern PREFIX = compile(
            "(?<!\\p{L})(?:dưới|tối đa|ngân sách|tầm)(?!\\p{L})"
                    + "(?:\\s*(?:(?:là|khoảng|tầm|chỉ|có|của mình|của tôi|của em|dưới|tối đa)(?!\\p{L})|:))*\\s*");

    private static final Pattern CLEAR = compile(
            "không giới hạn (?:ngân sách|giá|tiền)|ngân sách (?:không giới hạn|thoải mái)");

    private static final Pattern MILLION = compile(
            "(?:(?<n>\\d+(?:[.,]\\d+)?|mười(?!\\p{L})|" + W + ")\\s*)?" + MILLION_UNIT
                    + "(?:\\s*(?:(?<half>rưỡi)(?!\\p{L})"
                    + "|(?<th>\\d|" + W + ")\\s*trăm(?!\\p{L})(?:\\s*(?<tt>" + W + ")\\s*mươi(?!\\p{L}))?(?:\\s*" + K
                    + ")?"
                    + "|(?<td>\\d{1,3})(?!\\d)(?:\\s*" + K + ")?(?![\\d.,]*\\p{L})" + NOT_COUNT
                    + "|(?<tw>" + W + ")(?!\\s*mươi)" + NOT_COUNT + "))?");

    private static final Pattern HUNDRED = compile(
            "(?<h>\\d|" + W + ")\\s*trăm(?!\\p{L})"
                    + "(?:\\s*(?<half>rưỡi)(?!\\p{L})"
                    + "|\\s*(?<t>" + W + ")\\s*mươi(?!\\p{L})(?:\\s*(?<u>mốt(?!\\p{L})|lăm(?!\\p{L})|" + W + "))?)?"
                    + "(?:\\s*" + K + ")?(?!\\s*" + MILLION_UNIT + ")");

    private static final Pattern THOUSAND = compile("(?<n>\\d+(?:[.,]\\d+)*)\\s*" + K);

    private static final Pattern DONG = compile(
            "(?<n>\\d{1,3}(?:[.,]\\d{3})+|\\d{5,})\\s*(?:đồng|vnđ|vnd|đ)?(?!\\p{L}|\\d|[.,]\\d)");

    private BudgetParser() {
    }

    /**
     * Tin nhắn người dùng xếp từ cũ đến mới; lấy ngân sách gần nhất, null nếu không
     * có.
     */
    static Long resolve(List<String> userMessages) {
        for (int i = userMessages.size() - 1; i >= 0; i--) {
            String text = normalize(userMessages.get(i));
            if (CLEAR.matcher(text).find()) {
                return null;
            }
            Long budget = parse(text);
            if (budget != null) {
                return budget;
            }
        }
        return null;
    }

    static Long parse(String message) {
        String text = normalize(message);
        Matcher prefix = PREFIX.matcher(text);
        Long result = null;
        while (prefix.find()) {
            Long amount = amountAt(text.substring(prefix.end()));
            if (amount != null && amount > 0) {
                result = amount;
            }
        }
        return result;
    }

    private static Long amountAt(String s) {
        Matcher m = MILLION.matcher(s);
        if (m.lookingAt()) {
            long value = m.group("n") == null ? 1_000_000 : scale(m.group("n"), 1_000_000);
            if (m.group("half") != null) {
                value += 500_000;
            } else if (m.group("th") != null) {
                value += digit(m.group("th")) * 100_000L + digit(m.group("tt")) * 10_000L;
            } else if (m.group("td") != null) {
                String tail = m.group("td");
                value += Long.parseLong(tail) * (tail.length() == 1 ? 100_000 : tail.length() == 2 ? 10_000 : 1_000);
            } else if (m.group("tw") != null) {
                value += digit(m.group("tw")) * 100_000L;
            }
            return value;
        }
        m = HUNDRED.matcher(s);
        if (m.lookingAt()) {
            long thousands = digit(m.group("h")) * 100L + (m.group("half") != null ? 50 : 0)
                    + digit(m.group("t")) * 10L + digit(m.group("u"));
            return thousands * 1_000;
        }
        m = THOUSAND.matcher(s);
        if (m.lookingAt()) {
            return scale(m.group("n"), 1_000);
        }
        m = DONG.matcher(s);
        if (m.lookingAt() && m.group("n").replaceAll("[.,]", "").length() <= 12) {
            return Long.parseLong(m.group("n").replaceAll("[.,]", ""));
        }
        return null;
    }

    private static long scale(String number, long unit) {
        if (WORDS.containsKey(number)) {
            return WORDS.get(number) * unit;
        }
        String plain = number.matches("\\d{1,3}([.,]\\d{3})+")
                ? number.replaceAll("[.,]", "")
                : number.replace(',', '.');
        if (plain.length() > 12 || plain.indexOf('.') != plain.lastIndexOf('.') || plain.contains(",")) {
            return 0;
        }
        return new BigDecimal(plain).multiply(BigDecimal.valueOf(unit)).longValue();
    }

    private static int digit(String s) {
        if (s == null) {
            return 0;
        }
        Integer word = WORDS.get(s);
        return word != null ? word : Integer.parseInt(s);
    }

    private static String normalize(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    private static Pattern compile(String regex) {
        return Pattern.compile(regex, Pattern.UNICODE_CHARACTER_CLASS);
    }
}