package vn.fitora.bootstrap.profile;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import vn.fitora.fashion.fit.BodyMeasurements;
import vn.fitora.fashion.fit.MeasurementPatch;
import vn.fitora.fashion.fit.MeasurementUpdater;

@RestController
public final class MeasurementsController {
    public static final String PATH = "/api/users/me/measurements";
    private static final Map<String, MeasurementPatch.Field> FIELDS = Map.of(
            "heightCm", MeasurementPatch.Field.HEIGHT_CM, "weightKg", MeasurementPatch.Field.WEIGHT_KG,
            "bustCm", MeasurementPatch.Field.BUST_CM, "waistCm", MeasurementPatch.Field.WAIST_CM,
            "hipCm", MeasurementPatch.Field.HIP_CM);
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonNodeFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(JsonNodeFeature.STRIP_TRAILING_BIGDECIMAL_ZEROES).build();
    private final MeasurementUpdater updater;

    public MeasurementsController(MeasurementUpdater updater) { this.updater = updater; }

    @PatchMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public MeasurementsResponse update(Authentication authentication, @RequestBody String body) {
        JsonNode json;
        try { json = MAPPER.readTree(body); }
        catch (JacksonException ex) { throw new IllegalArgumentException("Invalid JSON body."); }
        if (json == null || !json.isObject()) throw new IllegalArgumentException("Body must be an object.");
        EnumMap<MeasurementPatch.Field, BigDecimal> values = new EnumMap<>(MeasurementPatch.Field.class);
        for (var entry : json.properties()) {
            MeasurementPatch.Field field = FIELDS.get(entry.getKey());
            if (field == null) throw new IllegalArgumentException("Unsupported measurement field.");
            JsonNode value = entry.getValue();
            if (!value.isNull() && !value.isNumber()) throw new IllegalArgumentException("Measurement must be a number or null.");
            values.put(field, value.isNull() ? null : value.decimalValue());
        }
        BodyMeasurements result = updater.update(UUID.fromString(authentication.getName()), new MeasurementPatch(values));
        return new MeasurementsResponse(result.heightCm(), result.weightKg(), result.bustCm(), result.waistCm(), result.hipCm());
    }
}
