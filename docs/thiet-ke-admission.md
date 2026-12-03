# Thiết kế admission và giới hạn tài nguyên cho run

Ngày chốt: 03/12/2026. Admission đã được triển khai cho chat đồng bộ: mặc định tối đa 10 lượt xử lý đồng thời mỗi instance, cấu hình qua `FITORA_RUN_CAPACITY`; hết chỗ trả HTTP 503 với mã `RUN_OVERLOADED`, và tiếp tục giữ chỗ cho worker chưa thực sự dừng sau timeout. Giá trị 10 là điểm bắt đầu có thể cấu hình, chưa phải kết quả đo công suất.

## Mục tiêu và phạm vi

Core kiểm soát số lượt chat đang giữ tài nguyên trên một instance, bao gồm giai đoạn chuẩn bị sau khi giữ chỗ, thực thi và hoàn tất, cũng như worker chưa dừng sau timeout. Bảo vệ số công việc agent trong tiến trình, không khẳng định giới hạn cứng mọi kết nối database, bộ nhớ hay công việc provider bên ngoài. Bootstrap cấu hình và ánh xạ HTTP; Infrastructure vẫn sở hữu lưu trữ. Không phụ thuộc domain Fashion, Redis hay hàng đợi. Thiết kế multi-instance và quota chia sẻ giữa instance là công việc riêng.

## Luồng admission

1. Xác thực, kiểm tra request và quyền truy cập hội thoại; kiểm tra requestId đã tồn tại theo contract hiện có. Không để admission tiết lộ thông tin của hội thoại không thuộc người dùng.
2. Giữ khóa hội thoại trong cùng instance. Nếu đã bận, trả `CONVERSATION_BUSY`, kể cả khi đã hết chỗ toàn instance.
3. Thử giữ một permit trong giới hạn instance bằng thao tác thread-safe, không chờ trong hàng đợi. Nếu thất bại, nhả khóa hội thoại và trả HTTP 503 `RUN_OVERLOADED`; không mở stream, không tạo run, không ghi tin nhắn và không gọi agent/provider. Không phát sinh runId cho request chưa được nhận.
4. Khi đã giữ permit, lưu tin nhắn và tạo run trong transaction hiện hành. Nếu phát hiện requestId trùng đồng thời khi commit, rollback và trả kết quả trùng tương ứng; nếu ghi thất bại, giải phóng các tài nguyên đã giữ theo đúng đường lỗi. Một requestId trùng chưa được commit tại thời điểm kiểm tra ban đầu có thể nhận overload nếu không còn permit; sau đó client có thể tra cứu hoặc gửi lại cùng requestId.
5. Sau khi run được chấp nhận, thực thi theo deadline và retry hiện có; ghi outcome cuối trước khi thông báo hoàn tất. Giữ permit cho đến khi cả xử lý request/finalization và worker đã thực sự kết thúc. Timeout hay yêu cầu interrupt không tự chứng minh worker đã dừng. Đảm bảo giải phóng permit đúng một lần kể cả lỗi khởi tạo, lỗi ghi, ngắt và kết quả về muộn.

Một run có thể đã `TIMED_OUT` nhưng vẫn chiếm permit vì worker chưa dừng. Nếu worker không bao giờ dừng, permit vẫn bị giữ và hệ thống có thể hết chỗ; đây là đánh đổi bảo vệ tài nguyên, cần đo và theo dõi, không phải khả năng tự phục hồi bảo đảm. Việc provider đã nhận request có thể tiếp tục xử lý từ xa ngay cả sau khi worker cục bộ dừng.

## HTTP, idempotency và streaming

Overload là lỗi admission của instance, khác lỗi hội thoại bận (`CONVERSATION_BUSY`) và timeout của run đã nhận (`RUN_TIMED_OUT`). Phản hồi quá tải đề xuất `application/problem+json`, status 503 và code `RUN_OVERLOADED`, thông báo an toàn; không hứa `Retry-After` khi chưa có ước tính có cơ sở. Client có thể retry có giới hạn với backoff và jitter; nếu dùng requestId thì giữ nguyên ID và nội dung. Request chưa được nhận không dự trữ requestId vĩnh viễn.

Với chat đồng bộ, 503 trả trực tiếp trước khi bắt đầu run. Khi triển khai streaming theo ADR 0002, quyết định admission vẫn xảy ra trước khi mở stream; timeout hoặc lỗi sau admission dùng terminal event theo thiết kế streaming tương lai. Không thay đổi API streaming trong lát cắt này.

## Metrics, an toàn và xác minh

Ghi riêng số lượt bị từ chối do bận và do quá tải; quan sát số permit đã giữ, giới hạn cấu hình và số worker còn chạy sau timeout, tách khỏi metric số run logic `RUNNING`. Không dùng userId, conversationId hoặc runId làm metric label; log chẩn đoán không chứa token, nội dung hội thoại hoặc payload provider. Metrics nội bộ không đồng nghĩa endpoint giám sát đã được expose.

Kiểm thử với giới hạn nhỏ và latch để xác định thứ tự: chấp nhận đến giới hạn; request ở hội thoại khác trả 503 không ghi database và không gọi agent; cùng hội thoại trả busy ngay cả khi đầy; sau khi worker và finalization kết thúc thì chấp nhận lại. Kiểm tra đồng thời giành permit không vượt giới hạn; lỗi begin, failure, timeout, worker phớt lờ interrupt, lỗi ghi kết quả và requestId trùng không làm rò rỉ permit hoặc giải phóng sớm; quyền truy cập được kiểm tra trước admission; đo counters/gauges và contract HTTP 503 trên PostgreSQL/Testcontainers. Test cần kiểm soát thread, không dựa vào chờ ngẫu nhiên.

## Timeout database và công việc tiếp theo

Deadline hiện chưa ràng buộc từng truy vấn hay thời gian lấy connection. Thiết kế và kiểm thử timeout cho thao tác database thuộc run cần là lát cắt tiếp theo, xác định rõ acquisition, statement, transaction/finalization và cách xử lý khi không ghi được trạng thái; không đặt timeout toàn cục làm ảnh hưởng tùy tiện auth, migration hoặc tác vụ khác. Không khẳng định thời gian phản hồi cứng khi database bị treo. Sau đó đo tải với workload, tài nguyên và ngưỡng đã thống nhất; thay đổi giới hạn 10 dựa trên kết quả đo.
