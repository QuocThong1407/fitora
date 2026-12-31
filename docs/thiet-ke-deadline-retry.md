# Thiết kế deadline và retry cho run

Ngày chốt: 03/12/2026. Chủ dự án chọn deadline mặc định 60 giây cho một run, tối đa hai lần gọi model cho mỗi thao tác đủ điều kiện retry, và HTTP 504 khi run đồng bộ hết deadline. Đây là các giá trị khởi đầu, cần đánh giá lại với Gemini thật và tải thực tế.

Cấu hình `FITORA_RUN_TIMEOUT` dùng cú pháp duration của Spring, mặc định `60s`. Trong run, cả embedding và chat đều dùng tối đa hai attempt mặc định cho lỗi tạm thời; ngoài run, adapter thực hiện một lần gọi, ví dụ khi seed. Timeout HTTP cho mỗi attempt tối đa 30 giây và không vượt thời gian run còn lại. `ProviderRetryPolicy` áp dụng **exponential backoff kèm jitter** (`baseDelay * 2^(attempt-1)` cộng jitter tối đa 25%, mặc định `baseDelay=250ms`, `maxDelay=2s`), lấy giá trị lớn hơn giữa backoff và `Retry-After` của provider, và chỉ thử lại khi còn ít nhất 100 ms sau khoảng chờ.

## Phạm vi và ranh giới

Áp dụng cho một lượt chat đã được chấp nhận và ghi nhận run; không bao gồm xác thực và kiểm tra quyền trước admission. Deadline bắt đầu tại thời điểm acceptance được commit và dùng đồng hồ đơn điệu để tính thời gian còn lại. Tổng ngân sách bao gồm phân loại intent, agent, các phụ thuộc và khoảng chờ retry. Thời gian để ghi nhận kết quả cuối cùng có thể kéo dài sau deadline nếu database chậm hoặc không sẵn sàng; không khẳng định response HTTP luôn về đúng giây thứ 60.

Core sở hữu deadline, quyết định retry và kết quả run; Infrastructure ánh xạ lỗi provider sang lỗi trung lập và áp dụng timeout transport trong ngân sách được cấp; Bootstrap cấu hình và ánh xạ HTTP. Fashion không chọn chính sách retry chung. Không giữ transaction trong lúc gọi provider.

## Kết quả và tính nhất quán

Một run có thể kết thúc COMPLETED, FAILED, TIMED_OUT hoặc INTERRUPTED. Timeout được lưu với mã RUN_TIMED_OUT; API chat đồng bộ đề xuất HTTP 504 cùng runId và sessionId sau khi lưu thành công, API tra cứu trả TIMED_OUT cho chủ sở hữu. Đây là thay đổi enum response; cập nhật OpenAPI và client. Dùng migration mới, không sửa V9.

Sau deadline không chấp nhận kết quả agent đến muộn hoặc lưu nó làm assistant message. Chỉ một chuyển trạng thái cuối được thắng và message thành công phải được ghi trong cùng transaction với COMPLETED. Khi database không ghi được trạng thái timeout, không báo như thể đã lưu thành công; giữ khả năng khôi phục và ghi nhận lỗi an toàn. Chặn lượt khác trong cùng hội thoại nếu công việc cũ chưa thực sự ngừng và có thể ảnh hưởng tính nhất quán; không giả định interrupt hủy được mọi IO hoặc tác dụng phía provider.

Runtime chờ agent trên virtual thread và yêu cầu ngắt khi hết hạn. Nếu agent không phản hồi ngắt, HTTP vẫn có thể nhận timeout sau khi lưu trạng thái, nhưng hội thoại tiếp tục báo bận tới khi tác vụ thật sự kết thúc. Các truy vấn database trong agent hiện chưa nhận timeout riêng từ deadline; chúng có thể tiếp tục chạy sau khi client nhận timeout. Không coi cơ chế này là giới hạn tài nguyên cứng hoặc chính sách admission toàn hệ thống.

Streaming chưa triển khai: sau khi stream mở, timeout được báo bằng terminal event khi có thể thay vì đổi HTTP status. Không tự phát lại response đã gửi. Hành vi mất kết nối vẫn là quyết định riêng chưa chốt.

## Retry model và phụ thuộc

Mỗi thao tác model chỉ được tối đa hai lần gọi tổng cộng, bao gồm lần đầu. Chỉ retry lỗi tạm thời đã phân loại, còn ngân sách và khi hành động có thể lặp an toàn; không retry lỗi xác thực, cấu hình, input không hợp lệ hoặc capability không hỗ trợ. Tôn trọng Retry-After nếu có và phù hợp ngân sách, không chờ vượt deadline. Giới hạn thời gian từng lần bằng thời gian run còn lại; tính cả thời gian chờ giữa các lần. Hủy retry khi run đã hết hạn hoặc bị ngắt.

Không retry chồng lớp: Gemini adapter không được âm thầm retry ngoài ngân sách của Core. RequestId ngăn tạo trùng run, không đảm bảo provider không xử lý hoặc tính phí nhiều lần. Tool có tác dụng phụ không tự retry; chỉ xem xét khi contract chứng minh an toàn lặp. Embedding dùng ngoài run, như seed, cần chính sách riêng rõ ràng và không được âm thầm áp đặt deadline chat.

## Circuit breaker của Gemini

Mỗi tiến trình backend có một circuit breaker Resilience4j dùng chung cho chat, embedding văn bản và embedding ảnh qua Gemini. Breaker tính từng lần gọi HTTP, gồm cả lần retry. Cửa sổ theo dõi 10 lần gọi gần nhất, tính từ khi có ít nhất 5 kết quả hợp lệ. Breaker mở khi tỷ lệ lỗi đạt 50%. HTTP 429, HTTP 5xx và lỗi kết nối hoặc đọc HTTP được tính là lỗi. Các lỗi HTTP khác, thao tác bị hủy và deadline đã hết trước khi gửi request không tham gia cửa sổ.

Trong 30 giây ở trạng thái mở, các lượt gọi Gemini bị từ chối ngay tại adapter. Từ chối này kết thúc retry của thao tác đó. Sau khoảng chờ, hai lượt gọi kế tiếp được dùng để thăm dò. Cả hai thành công thì breaker đóng. Nếu tỷ lệ lỗi thăm dò đạt 50%, breaker lại mở. Backend ghi log khi trạng thái thay đổi để đối chiếu trong lúc load test.

Mỗi backend trong Compose tự theo dõi lỗi và có thể chuyển trạng thái ở thời điểm khác nhau. PostgreSQL tiếp tục lưu hội thoại và run, còn trạng thái breaker nằm trong bộ nhớ của tiến trình.

## Kiểm chứng và giới hạn

Kiểm thử đồng hồ/ngân sách và số outbound attempt với provider stub: thành công sau lỗi tạm thời, lỗi vĩnh viễn, deadline hết trong lúc chờ, Retry-After vượt ngân sách, interrupt và dữ liệu không hợp lệ. Kiểm tra deadline ở bước classifier, model, embedding và truy vấn liên quan; kết quả muộn không được hoàn tất run; giữ isolation giữa hội thoại. Kiểm thử PostgreSQL thật cho migration/upgrade, transition và rollback; kiểm thử HTTP 504, OpenAPI và quyền tra cứu. Kiểm tra logs không chứa token hoặc nội dung hội thoại.

Không có bằng chứng Gemini thật hoặc giới hạn 60 giây phù hợp thực tế cho đến khi chạy với credential và đo tải. Thiết kế tool runtime và retry tool chi tiết vẫn là phần việc sau.
