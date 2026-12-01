# Thống nhất dữ liệu sản phẩm

Chủ dự án đã chọn `fashion.products` làm bảng sản phẩm chính và bổ sung tồn kho giả lập vào bộ seed demo. API Catalog tiếp tục dùng hợp đồng trong [thiết kế Catalog](catalog-search-design.md).

## Dữ liệu sau V6

V5 thuộc về thay đổi hồ sơ người dùng trên `develop`; migration Catalog được đổi từ V5 thành V6 trước khi nhánh Catalog được đưa lên remote. Database đã từng áp dụng V5 Catalog cũ sẽ có lịch sử Flyway khác và cần được đánh giá, xử lý riêng trước khi chạy bản này; không tự sửa bảng lịch sử Flyway.

`fashion.products` chứa UUID nội bộ, mã sản phẩm công khai `code`, tên, loại `product_type`, giá VND `price` và `in_stock`, cùng các thuộc tính mô tả, giới tính, style tags và size chart. Bảng `fashion.product_embeddings` tiếp tục tham chiếu sản phẩm bằng UUID.

Migration [V6](../fitora-infrastructure/src/main/resources/db/migration/V6__unify_product_catalog.sql) giữ UUID và embedding đã có, sinh mã ổn định từ UUID cho các dòng cũ, rồi chuyển từng dòng của `fashion.product` vào bảng chính với mã, giá và trạng thái hàng nguyên vẹn. Sau khi chuyển thành công, V6 xóa bảng `fashion.product` trong cùng transaction migration. Mã trùng làm migration thất bại để tránh ghi đè dữ liệu.

Dữ liệu V2 không có tồn kho được giữ với `in_stock = NULL` và không xuất hiện trong API Catalog cho tới khi có loại và tồn kho hợp lệ. Các dòng có trạng thái tồn kho phải có mã, loại hợp lệ, tên không rỗng và giá nguyên trong giới hạn API. Giá V2 chưa thỏa giới hạn được giữ lại khi tồn kho chưa biết. Các loại sản phẩm V2 không có trong bảng ánh xạ được giữ lại và cần được gán mã loại trước khi công khai.

| Category cũ | Mã `product_type` |
| --- | --- |
| Áo sơ mi | `shirt` |
| Áo thun | `t-shirt` |
| Áo khoác | `jacket` |
| Chân váy | `skirt` |
| Đầm | `dress` |
| Quần jeans | `jeans` |
| Quần tây/kaki | `trousers` |
| Quần short | `shorts` |

Hai dòng có cùng tên hoặc giá không tự động được gộp. Nếu cần xác nhận chúng là cùng một sản phẩm, cần đối chiếu bằng thông tin đáng tin cậy trước khi cập nhật.

## Seed và truy vấn

120 sản phẩm seed có loại và tồn kho giả lập rõ ràng. Theo thứ tự file và bản ghi, 100 sản phẩm còn hàng và 20 sản phẩm hết hàng. Seed chỉ chạy khi được bật, dùng mã được tạo từ category và tên để không tạo lại cùng một seed khi chạy lại. Các bản ghi seed được thêm ngay cả khi bảng đã có sản phẩm khác.

Nếu tên và category của seed trùng một sản phẩm đã có mã khác, loader dừng để người vận hành đối chiếu, không tự nhận đó là cùng một sản phẩm. Trường hợp này có thể gặp nếu dữ liệu seed cũ đã được nạp trước V6. Embedding của các seed mới được tính trước transaction ghi dữ liệu. Seed và Catalog cùng dùng bảng `fashion.products`.

## Kiểm tra và vận hành

Kiểm tra migration trên database mới và database V4 có dữ liệu trong cả hai bảng. Đối chiếu mã Catalog cũ, UUID và embedding, tồn kho, thứ tự phân trang và kết quả sau khi chạy lại seed. Sản phẩm có tồn kho chưa biết cần được cập nhật trước khi xuất hiện trên Catalog.

Database local cũ từng chạy PostgreSQL 17 với V2 Catalog riêng. Compose hiện dùng PostgreSQL 16 có pgvector và V2 Core. Database đó cần phương án chuyển dữ liệu riêng sau khi kiểm tra thực tế. Giữ nguyên migration đã áp dụng và không tự sửa lịch sử Flyway.

Phạm vi sử dụng vector trong Stylist vẫn cần được xác nhận. Một sản phẩm không có embedding vẫn có thể được xem qua Catalog.
