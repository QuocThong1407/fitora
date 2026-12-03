// fitora-domain-fashion/src/main/java/vn/fitora/fashion/stylist/StylistProfileProvider.java
package vn.fitora.fashion.stylist;

import java.util.UUID;
import vn.fitora.fashion.catalog.Gender;

/**
 * Mô tả hồ sơ người dùng (giới tính, chiều cao, cân nặng, style) để chèn vào
 * prompt. Trả null/rỗng nếu không có.
 */
@FunctionalInterface
public interface StylistProfileProvider {
    StylistProfileProvider NONE = userId -> null;

    String describe(UUID userId);

    /** Giới tính dùng để lọc sản phẩm; null nghĩa là không lọc. */
    default Gender gender(UUID userId) {
        return null;
    }
}