# Quy tắc của Visual Search

Tác giả: Chuyễn. Reviewer: Thông. Ngày: 04/12/2026.
Nguồn: `VisualSearchAgent`, `ImageUploadService`, `JdbcProductRetriever`, `InfrastructureCatalogConfiguration`, migration V12, `application.yml` trên `develop` (đã đọc).

## 1. Luồng

1. Bootstrap nhận ảnh (`ImageUploadService.prepare`): kiểm tra rồi đổi thành vector bằng `ImageEmbedder` (model `gemini-embedding-2`). Không ghi ảnh ra đĩa.
2. Classifier thấy có ảnh đính kèm thì trả ngay intent `visual_search` (không hỏi LLM).
3. `VisualSearchAgent` lấy vector của ảnh đầu tiên (ảnh sau bị bỏ), tìm TOP_K=5, không lọc giới/giá.
4. Chỉ giữ món có điểm >= MIN_SCORE (0,35).
5. Không còn món nào: nói chưa tìm thấy món giống ảnh. Có món: trả `PRODUCT_LIST` gồm `productId`, `name`, `category`, `price`, `score`.
6. Agent không gọi LLM.

## 2. Dữ liệu vector

- Bảng `fashion.product_embeddings_mm` (migration V12): `product_id` (PK, khóa ngoại tới `fashion.products`, xóa theo), `embedding vector(768)`, index HNSW theo cosine.
- Ảnh và văn bản cùng một không gian vector của `gemini-embedding-2`.
- Bảng `product_embeddings` (model text) giữ nguyên cho Stylist và Fit Advisor.
- Hai bean `ProductRetriever`: `productRetriever` (`@Primary`, bảng text) và `visualProductRetriever` (bảng mm). Visual Search dùng bean sau.
- Điểm = 1 - khoảng cách cosine. Retriever ném lỗi nếu vector không đủ 768 chiều hoặc topK <= 0.

## 3. Kiểm tra ảnh (ImageUploadService)

| Điều kiện | Mã lỗi | HTTP |
|---|---|---|
| Không có ảnh hoặc rỗng | IMAGE_REQUIRED | 400 |
| Lớn hơn 5 MB | IMAGE_TOO_LARGE | 413 |
| Không phải JPEG, PNG, WebP | IMAGE_UNSUPPORTED_TYPE | 400 |
| Embed ảnh thất bại | IMAGE_EMBEDDING_FAILED | 503 |

- Loại ảnh nhận dạng bằng byte đầu của file, không tin tên file hay Content-Type.
- Hạn embed ảnh: 20 giây.
- Trả thêm SHA-256 của ảnh gốc; `ConversationService` dùng nó để cùng `requestId` với ảnh khác không bị coi là gửi lại.

## 4. Ngưỡng 0,35

Theo ghi chú trong code: đo trên 13 ảnh, ảnh có trong kho có điểm >= 0,416, ảnh không có trong kho <= 0,301; chọn 0,35 nằm giữa hai nhóm. Không có file báo cáo đi kèm (đã tìm trong repo), nguồn duy nhất là ghi chú này. Mẫu nhỏ, cần đo lại khi đổi model hoặc thêm sản phẩm.

## 5. Lỗi

Lỗi khi tìm: câu xin lỗi, `metadata.error = upstream_failure`, run FAILED (503).

## 6. Giới hạn đã biết

- Chỉ dùng ảnh đầu tiên.
- Không lọc theo giới hay ngân sách.
- Chưa có báo cáo đo ngưỡng đi kèm (nên lưu kết quả 13 ảnh vào docs).
