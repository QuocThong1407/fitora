// fitora-domain-fashion/src/main/java/vn/fitora/fashion/fit/SizeEntry.java
package vn.fitora.fashion.fit;

/**
 * Một dòng trong size_chart. bust/waist/hip/length/inseam là một giá trị cm,
 * null nếu loại sản phẩm không có (vd chân váy không có bust, chỉ jeans/tây có
 * inseam).
 * heightCm và weightKg là khoảng.
 */
public record SizeEntry(
        String size,
        Double bust,
        Double waist,
        Double hip,
        Double length,
        Double inseam,
        Range heightCm,
        Range weightKg) {
}