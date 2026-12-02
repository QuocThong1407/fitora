package vn.fitora.fashion.fit;

import java.util.UUID;

/** Updates an existing user's measurements; implementations must preserve omitted fields. */
public interface MeasurementUpdater {
    BodyMeasurements update(UUID userId, MeasurementPatch patch);
}
