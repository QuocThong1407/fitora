// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/SizeRecommendation.java
package vn.fitora.fashion.fit;

import java.util.List;

/**
 * size chỉ có giá trị khi status = RECOMMENDED.
 * usedMeasurements: tên các số đo đã dùng (bust, waist, hip).
 * notes: lưu ý bằng tiếng Việt (chiều cao, cân nặng, số đo vượt chart).
 */
public record SizeRecommendation(
        SizeFitStatus status,
        String size,
        List<String> usedMeasurements,
        List<String> notes) {
}