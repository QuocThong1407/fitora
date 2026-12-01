# Thiết kế API tìm sản phẩm FITORA

Đặc tả cho lát cắt catalog đầu tiên. Khách chưa đăng nhập có thể duyệt và lọc các sản phẩm lưu trong PostgreSQL. Phần tìm kiếm trong Fashion cũng là điểm gọi nội bộ cho Stylist khi tích hợp tool. Xem [yêu cầu FR-02 và FR-04](REQUIREMENTS.md#fashion-stylist) và [ranh giới module](ARCHITECTURE.md#module-boundaries).

## Hợp đồng HTTP

`GET /api/catalog/products` là endpoint công khai, chỉ đọc. Hai bộ lọc độc lập và kết hợp theo điều kiện AND khi cùng xuất hiện. Hợp đồng máy đọc được nằm trong [đặc tả OpenAPI của FITORA](openapi/fitora.yaml).

| Tham số | Kiểu và giới hạn | Khi bỏ qua |
| --- | --- | --- |
| `type` | Mã loại từ 1 đến 40 ký tự, chữ thường ASCII và chữ số, các nhóm có thể ngăn bằng dấu gạch ngang. So khớp chính xác. Ví dụ `shirt`, `shoes`. | Mọi loại |
| `maxPrice` | Số nguyên VND từ 0 đến 2.147.483.647. Chấp nhận chuỗi chữ số thập phân và lấy sản phẩm có `priceVnd <= maxPrice`. | Mọi mức giá |
| `page` | Số nguyên dương từ 1 đến 2.147.483.647, dạng chữ số thập phân. Mỗi trang trả tối đa 20 sản phẩm. | Trang 1 |

`type` đúng định dạng nhưng chưa có sản phẩm tương ứng cho kết quả rỗng. Tham số rỗng, sai định dạng, ngoài giới hạn, trùng tên hoặc ngoài ba tham số đã nêu trả `400`. Stylist sau này ánh xạ câu “dưới 300.000 đồng” thành giới hạn bao gồm 300.000 đồng.

### Kết quả thành công

`200 OK`, `application/json`. Mỗi phần tử có `code`, `name` và `type` dạng chuỗi, `priceVnd` dạng số nguyên, cùng `availability` nhận `IN_STOCK` hoặc `OUT_OF_STOCK`. Client hiển thị **Hết hàng** cho `OUT_OF_STOCK`. Dữ liệu về lượt bán và đánh giá sẽ được xem xét khi có nguồn dữ liệu.

Sắp xếp toàn bộ kết quả theo ba tiêu chí lần lượt là còn hàng trước, giá tăng dần trong mỗi nhóm, rồi mã tăng dần khi đồng giá. Sản phẩm hết hàng vẫn xuất hiện khi khớp, kể cả khi toàn bộ kết quả đều hết hàng.

Ví dụ cho `GET /api/catalog/products?type=shirt&maxPrice=300000` với một catalog có hai sản phẩm khớp:

```json
{
  "items": [
    {
      "code": "SHIRT-001",
      "name": "Áo sơ mi trắng",
      "type": "shirt",
      "priceVnd": 300000,
      "availability": "IN_STOCK"
    },
    {
      "code": "SHIRT-002",
      "name": "Áo sơ mi xanh",
      "type": "shirt",
      "priceVnd": 250000,
      "availability": "OUT_OF_STOCK"
    }
  ],
  "nextPage": null
}
```

`nextPage` là số trang kế tiếp hoặc `null` khi hết kết quả. Khi bấm **Xem thêm**, client gửi lại cùng bộ lọc với `page=nextPage` và nối danh sách mới vào danh sách đang xem. Khi đổi bộ lọc, client bắt đầu lại từ trang 1. Nếu không có sản phẩm khớp hoặc trang được yêu cầu nằm ngoài dữ liệu hiện có, trả `{"items":[],"nextPage":null}`.

### Lỗi

Lỗi của endpoint dùng `application/problem+json` theo [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457.html). Client dựa vào mã HTTP và trường `code`. Nội dung chi tiết gửi ra ngoài chỉ chứa thông tin an toàn.

| HTTP | `code` | Điều kiện |
| --- | --- | --- |
| `400 Bad Request` | `INVALID_QUERY_PARAMETER` | Tham số không hợp lệ. Trả thêm `parameter` để chỉ rõ tên tham số. |
| `503 Service Unavailable` | `CATALOG_UNAVAILABLE` | PostgreSQL tạm thời không truy cập được hoặc truy vấn hết thời gian. |
| `500 Internal Server Error` | `INTERNAL_ERROR` | Lỗi ứng dụng hoặc lỗi truy vấn ngoài các trường hợp tạm thời đã phân loại. |

Ví dụ khi gọi với `maxPrice=-1`:

```json
{
  "type": "about:blank",
  "title": "Bad Request",
  "status": 400,
  "code": "INVALID_QUERY_PARAMETER",
  "parameter": "maxPrice",
  "detail": "maxPrice phải là số nguyên VND từ 0 đến 2147483647."
}
```

## Bảng PostgreSQL

Catalog và bộ tìm kiếm vector cùng đọc `fashion.products`. UUID `id` là khóa nội bộ và liên kết với embedding. `code` là mã công khai duy nhất, `product_type` là mã loại, `price` lưu giá VND và `in_stock` lưu tình trạng còn hàng.

[V5](../fitora-infrastructure/src/main/resources/db/migration/V5__unify_product_catalog.sql) bổ sung các cột Catalog, chuyển các dòng từ `fashion.product` sang `fashion.products`, giữ nguyên mã và tồn kho của các dòng cũ, rồi xóa bảng cũ trong cùng migration. UUID và embedding cũ được giữ nguyên. Dòng cũ chưa rõ tồn kho có `in_stock = NULL` và chưa xuất hiện trong API cho đến khi được cập nhật. Trạng thái tồn kho của bộ seed là dữ liệu giả lập phục vụ demo.

Adapter JDBC lọc `in_stock IS NOT NULL`, dùng prepared statement và thời hạn truy vấn 5 giây. Kết quả được sắp xếp theo tồn kho, giá và mã trước khi chia trang. Khi dữ liệu đổi giữa các request, phân trang theo offset có thể lặp hoặc bỏ qua mục. [PostgreSQL 17 về phân trang](https://www.postgresql.org/docs/17/queries-limit.html)

## Luồng xử lý và trách nhiệm

1. **Bootstrap** mở đúng phương thức `GET` trên đúng đường dẫn catalog, kiểm tra query parameters, gọi use case và chuyển kết quả sang DTO HTTP. Spring Security tiếp tục áp dụng chính sách truy cập theo cấu hình cho các đường dẫn khác.
2. **Fashion** sở hữu kiểu dữ liệu tìm kiếm, use case và repository port bằng Java thuần. Port biểu diễn kết quả rỗng và lỗi catalog thành hai kết quả phân biệt. Stylist có thể gọi use case trong cùng tiến trình khi tool được triển khai.
3. **Infrastructure** triển khai repository port, ánh xạ rõ schema `fashion`, bảo đảm thứ tự và giới hạn ngay tại PostgreSQL, rồi chuyển dữ liệu về mô hình của Fashion. Bootstrap ánh xạ lỗi tạm thời thành `503` và giữ SQL, thông tin kết nối, stack trace trong phạm vi chẩn đoán nội bộ phù hợp.

## Nghiệm thu

| Trường hợp | Kết quả cần kiểm chứng |
| --- | --- |
| Khách chưa đăng nhập duyệt catalog | `GET` trả `200`. Các thao tác ghi qua đường dẫn sản phẩm bị từ chối. |
| Chỉ lọc loại, chỉ lọc giá, lọc cả hai | Từng bộ lọc hoạt động riêng và kết hợp AND. Áo giá đúng 300.000 đồng khớp, áo giá 300.001 đồng bị loại khi `maxPrice=300000`. |
| Còn hàng, hết hàng và đồng giá | Món còn hàng đứng trước món hết hàng rẻ hơn. Trong mỗi nhóm, giá tăng dần và mã phân định thứ tự khi đồng giá. |
| Mọi sản phẩm phù hợp đều hết hàng | `200` với danh sách sản phẩm `OUT_OF_STOCK`. |
| Có 22 sản phẩm phù hợp | Trang 1 có đúng 20 mục, `nextPage=2`. Trang 2 có hai mục còn lại theo đúng thứ tự, `nextPage=null`. Không lặp hoặc bỏ sót khi dữ liệu giữ nguyên. |
| Không khớp, giá sai và lỗi PostgreSQL | Ba kết quả phân biệt qua `200` với mảng rỗng, `400` và `503`. Lỗi bất ngờ trả `500` với thông báo an toàn. |
| Migration | V1 đến V5 áp dụng được vào PostgreSQL mới. Database V4 giữ được sản phẩm, mã, tồn kho và embedding khi nâng cấp. Kiểm tra mã trùng, giá âm, tên rỗng và tồn kho chưa biết. |

Bộ mẫu dành cho test phân trang cần 22 áo khớp gồm 20 áo còn hàng và hai áo hết hàng, một áo có giá đúng ngưỡng và ít nhất hai áo đồng giá. Thêm một áo vượt ngưỡng và một loại chỉ có sản phẩm hết hàng để kiểm tra bộ lọc và tồn kho.

## Chạy demo local

1. Chạy `.\scripts\dev.ps1 db-up` để khởi động PostgreSQL.
2. Chạy `.\scripts\dev.ps1 run` để khởi động backend và áp dụng các migration Flyway.
3. Mở cửa sổ PowerShell khác trong thư mục repo và chạy `.\scripts\dev.ps1 db-seed-catalog`. Có thể chạy lại lệnh này. Các mã đã tồn tại giữ dữ liệu hiện có.
4. Gọi `GET http://localhost:8080/api/catalog/products?type=shirt&maxPrice=300000` từ Postman. Nếu `.env` đặt cổng khác, dùng cổng ứng dụng đã cấu hình. Gửi thêm `page=2` để mô phỏng nút **Xem thêm**.

Chạy `.\scripts\dev.ps1 test` cho bộ test nhanh và `.\scripts\dev.ps1 verify` cho bộ test tích hợp với PostgreSQL Testcontainers. Tham chiếu mã và phương thức HTTP theo [RFC 9110](https://www.rfc-editor.org/rfc/rfc9110.html).
