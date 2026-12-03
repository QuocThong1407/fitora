// fitora-bootstrap/src/main/java/vn/fitora/bootstrap/profile/ProfileController.java
package vn.fitora.bootstrap.profile;

import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.catalog.Gender;
import vn.fitora.fashion.profile.ProfilePatch;
import vn.fitora.fashion.profile.ProfileUpdater;

@RestController
public final class ProfileController {
    public static final String PATH = "/api/users/me/profile";
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final ProfileUpdater updater;

    public ProfileController(ProfileUpdater updater) {
        this.updater = updater;
    }

    public record ProfileResponse(String gender, String stylePreference) {
    }

    @PatchMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ProfileResponse update(Authentication authentication, @RequestBody String body) {
        JsonNode json;
        try {
            json = MAPPER.readTree(body);
        } catch (JacksonException ex) {
            throw new IllegalArgumentException("Invalid JSON body.");
        }
        if (json == null || !json.isObject()) {
            throw new IllegalArgumentException("Body must be an object.");
        }
        boolean genderSet = false;
        boolean styleSet = false;
        Gender gender = null;
        String style = null;
        for (var entry : json.properties()) {
            JsonNode value = entry.getValue();
            switch (entry.getKey()) {
                case "gender" -> {
                    genderSet = true;
                    if (value.isNull()) {
                        gender = null;
                    } else if (value.isTextual()) {
                        gender = Gender.valueOf(value.asString());
                    } else {
                        throw new IllegalArgumentException("Gender must be a string or null.");
                    }
                }
                case "stylePreference" -> {
                    styleSet = true;
                    if (value.isNull()) {
                        style = null;
                    } else if (value.isTextual()) {
                        style = value.asString();
                    } else {
                        throw new IllegalArgumentException("Style preference must be a string or null.");
                    }
                }
                default -> throw new IllegalArgumentException("Unsupported profile field.");
            }
        }
        var view = updater.update(UUID.fromString(authentication.getName()),
                new ProfilePatch(genderSet, gender, styleSet, style));
        return new ProfileResponse(view.gender() == null ? null : view.gender().name(), view.stylePreference());
    }
}