package vn.fitora.fashion;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import vn.fitora.core.AgentRequest;
import vn.fitora.core.IntentClassifier;

/** Limited keyword classifier for deterministic local demonstrations only. */
public final class MockFashionIntentClassifier implements IntentClassifier {
    private static final Pattern SIZE = Pattern.compile("\\b(size|kich co|so do|vong eo|vong nguc|vua nguoi)\\b");
    private static final Pattern STYLE = Pattern.compile("\\b(phoi do|trang phuc|goi y|outfit|phong cach)\\b");

    @Override
    public String classify(AgentRequest request, Set<String> registeredIntents) {
        String normalized = Normalizer.normalize(request.message().toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        String intent = SIZE.matcher(normalized).find() ? "size_advice"
                : STYLE.matcher(normalized).find() ? "outfit_suggestion" : "unknown";
        return registeredIntents.contains(intent) ? intent : "unknown";
    }
}
