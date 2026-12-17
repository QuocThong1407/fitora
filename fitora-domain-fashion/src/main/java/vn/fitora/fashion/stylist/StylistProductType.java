package vn.fitora.fashion.stylist;

import java.text.Normalizer;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

/** Resolves one catalog type from an explicit request or a refinement of that request. */
final class StylistProductType {
    static final String QUESTION = "Bạn muốn tìm loại sản phẩm nào, ví dụ áo sơ mi, quần jeans hay giày?";
    private static final Pattern TYPE_CODE = Pattern.compile(
            "\\b(?:mã loại|ma loai)(?:\\s*:\\s*|\\s+)([a-z0-9]+(?:-[a-z0-9]+)*)(?![\\p{L}\\p{N}-])");
    private static final Pattern REFINEMENT = Pattern.compile(
            "^(?:(?:giảm|tăng|đổi giá|đổi ngân sách|hạ giá|hạ ngân sách|ngân sách|tối đa|dưới|giá|"
                    + "mẫu khác|món khác|cái đó|loại đó|không giới hạn)(?=\\b)|\\d)");
    private static final Map<String, Pattern> ALIASES = Map.ofEntries(
            Map.entry("shirt", words("sơ mi|so mi|shirt")),
            Map.entry("t-shirt", words("áo thun|áo phông|ao thun|ao phong|t-shirt|tee")),
            Map.entry("jacket", words("áo khoác|ao khoac|jacket")),
            Map.entry("skirt", words("chân váy|chan vay|skirt")),
            Map.entry("dress", words("đầm|váy liền|vay lien|dress")),
            Map.entry("jeans", words("quần jean|quan jean|jeans")),
            Map.entry("trousers", words("quần tây|quan tay|kaki|trousers")),
            Map.entry("shorts", words("quần short|quần ngắn|quan short|quan ngan|shorts")),
            Map.entry("shoes", words("giày(?!\\s+bốt)|giay|shoes")),
            Map.entry("boots", words("bốt|boots")));

    private StylistProductType() { }

    static Optional<String> resolve(String request, List<Message> history) {
        String current = normalize(request);
        Set<String> types = mentionedTypes(current);
        if (!types.isEmpty() || !isRefinement(current)) return single(types);

        // The current message may already be the last entry in history.
        int index = history.size() - 1;
        if (index >= 0 && history.get(index).role() == MessageRole.USER
                && request.equals(history.get(index).content())) index--;
        for (; index >= 0; index--) {
            Message previous = history.get(index);
            if (previous.role() == MessageRole.ASSISTANT && QUESTION.equals(previous.content())) break;
            if (previous.role() != MessageRole.USER) continue;
            String text = normalize(previous.content());
            types = mentionedTypes(text);
            if (!types.isEmpty() || !isRefinement(text)) return single(types);
        }
        return Optional.empty();
    }

    private static Set<String> mentionedTypes(String text) {
        Set<String> types = new HashSet<>();
        var codes = TYPE_CODE.matcher(text);
        while (codes.find()) {
            if (codes.group(1).length() <= 40) types.add(codes.group(1));
        }
        ALIASES.forEach((type, pattern) -> {
            if (pattern.matcher(text).find()) types.add(type);
        });
        return types;
    }

    private static Optional<String> single(Set<String> types) {
        return types.size() == 1 ? Optional.of(types.iterator().next()) : Optional.empty();
    }

    private static boolean isRefinement(String text) {
        return REFINEMENT.matcher(text).find();
    }

    private static Pattern words(String alternatives) {
        return Pattern.compile("(?<![\\p{L}\\p{N}-])(?:" + alternatives + ")(?![\\p{L}\\p{N}-])");
    }

    private static String normalize(String text) {
        return Normalizer.normalize(text.strip(), Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }
}
