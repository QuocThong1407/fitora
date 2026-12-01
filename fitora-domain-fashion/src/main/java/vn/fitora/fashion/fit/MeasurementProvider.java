// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/MeasurementProvider.java
package vn.fitora.fashion.fit;

import java.util.Optional;
import java.util.UUID;

public interface MeasurementProvider {
    /** Rỗng nếu người dùng chưa có dòng trong fashion.user_profiles. */
    Optional<BodyMeasurements> find(UUID userId);
}