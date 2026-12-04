# Thiết kế timeout database cho luồng run

Ngày 03/12/2026, chủ dự án đồng ý phạm vi persistence của run, giới hạn khởi đầu mỗi câu SQL 3 giây và chờ khóa 1 giây, cùng HTTP 503 khi kết quả ghi chưa xác định. Các giới hạn đã được triển khai cho `JdbcConversationStore`, cấu hình bằng `FITORA_RUN_DB_STATEMENT_TIMEOUT_MS` và `FITORA_RUN_DB_LOCK_TIMEOUT_MS`; cần đánh giá lại bằng đo tải.

## Phạm vi

Áp dụng cho kiểm tra quyền và requestId liên quan chat, transaction tạo run và message, cập nhật outcome, và tra cứu run. Không thay timeout chung của auth, seed, migration hoặc Fashion; truy vấn Fashion và tool cần thiết kế riêng khi tích hợp. Pool Hikari hiện dùng chung và chờ connection tối đa 10 giây; giới hạn này không phải 3 giây và không tự giảm theo deadline còn lại.

Các thao tác bắt đầu trước khi run được chấp nhận không nằm trong deadline 60 giây hiện nay. Sau deadline, finalization cần ngân sách riêng để cố gắng ghi outcome. Không hứa tổng request kết thúc trong 3 hay 60 giây.

## Ranh giới kỹ thuật cần xác minh

Infrastructure sở hữu transaction và ánh xạ lỗi. Có thể dùng `SET LOCAL` cho `statement_timeout` và `lock_timeout` trong transaction thực sự bao quanh câu lệnh, đảm bảo không rò rỉ sang connection được pool tái sử dụng. Mỗi statement có thể kéo dài tối đa timeout riêng; không coi đây là timeout tổng transaction, timeout chờ connection, hay bảo đảm timeout khi mạng bị gián đoạn. Kiểm tra transaction lồng nhau và việc áp dụng timeout trên đúng connection trước khi lựa chọn implementation; không đổi `TransactionTemplate` chung có thể ảnh hưởng auth.

Không giữ transaction khi đợi model. Khi có thể xác định lỗi và transaction rollback, không ghi nửa trạng thái. Khi mất kết nối lúc commit, kết quả có thể chưa xác định; không được khẳng định đã rollback hoặc tự chạy lại thao tác ghi. Trả HTTP 503 với thông báo an toàn về kết quả chưa xác định. Client tra cứu bằng runId khi biết hoặc requestId khi đã gửi sau khi database phục hồi; nếu không gửi requestId và chưa nhận runId thì không có bảo đảm tìm lại. Run còn RUNNING chưa tự được hòa giải khi tiến trình vẫn chạy; cơ chế recovery hiện chạy khi khởi động lại.

Timeout một statement không tự biến run thành TIMED_OUT: nếu deadline tổng chưa hết, đây là lỗi phụ thuộc; nếu deadline tổng hết, chỉ công bố TIMED_OUT sau khi lưu thành công. Lỗi finalization phải giữ thông tin về tình trạng chưa xác định, không trả thành công hoặc hứa trạng thái đã được lưu. Các mã lỗi, thông tin định danh và schema OpenAPI cụ thể cần được thiết kế và kiểm thử theo từng điểm thất bại.

## Kiểm thử và giới hạn còn lại

PostgreSQL Testcontainers kiểm tra câu lệnh chậm và chờ khóa dẫn đến rollback, API 503 không lộ lỗi SQL, và mô phỏng lỗi ngay sau khi commit để kiểm tra kết quả vẫn có thể tra cứu. Mô phỏng sau commit không phải ngắt mạng thực trong lúc COMMIT. Chưa xác minh đầy đủ pool cạn, ngắt mạng thực hay trường hợp commit chưa rõ khi khởi tạo run. Cơ chế timeout giới hạn từng statement và lock trong transaction, không bảo đảm hủy ngay mọi tác vụ hoặc giới hạn tổng transaction và pool wait.
