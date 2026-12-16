// fitora-domain-fashion/src/main/java/vn/fitora/fashion/routing/MockFashionIntentClassifier.java
package vn.fitora.fashion.routing;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import vn.fitora.core.agent.AgentRequest;
import vn.fitora.core.agent.IntentClassifier;
import vn.fitora.core.conversation.Message;
import vn.fitora.core.conversation.MessageRole;

/** Limited keyword classifier for deterministic local demonstrations only. */
public final class MockFashionIntentClassifier implements IntentClassifier {
    private static final String VISUAL_SEARCH = "visual_search";
    private static final Pattern SIZE = Pattern.compile("\\b(size|kich co|so do|vong eo|vong nguc|vua nguoi)\\b");
    private static final Pattern STYLE = Pattern.compile("\\b(phoi do|trang phuc|goi y|outfit|phong cach)\\b");

    @Override
    public String classify(AgentRequest request, Set<String> registeredIntents) {
        if (!request.attachments().isEmpty() && registeredIntents.contains(VISUAL_SEARCH)) {
            return VISUAL_SEARCH;
        }
        String intent = classifyText(request.message());
        if (intent.equals("unknown")) {
            var history = request.context().messages();
            for (int i = history.size() - 1; i >= 0; i--) {
                Message item = history.get(i);
                if (item.role() != MessageRole.USER || item.content().equals(request.message()))
                    continue;
                intent = classifyText(item.content());
                if (!intent.equals("unknown"))
                    break;
            }
        }
        return registeredIntents.contains(intent) ? intent : "unknown";
    }

    private static String classifyText(String message) {
        String normalized = Normalizer.normalize(message.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replace('đ', 'd');
        return SIZE.matcher(normalized).find() ? "size_advice"
                : STYLE.matcher(normalized).find() ? "outfit_suggestion" : "unknown";
    }
}