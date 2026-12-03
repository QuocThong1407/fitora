# Theo dõi lượt chạy chat

Mỗi lượt chat được tiếp nhận tạo một `runId`. Response thành công của `POST /api/chat` có thêm trường `runId`; các trường cũ vẫn được giữ. Client dùng JWT của chủ hội thoại để gọi `GET /api/runs/{runId}`.

Trạng thái gồm `RUNNING`, `COMPLETED`, `FAILED` và `INTERRUPTED`. Khi khởi động lại trên cấu hình MVP một instance, các run đang `RUNNING` được đánh dấu `INTERRUPTED`, không tự chạy lại. Không dùng cách phục hồi này cho nhiều instance cùng database.

Khi agent hoặc router báo lỗi kỹ thuật, chat trả `503` với mã `RUN_FAILED`, `runId` và `sessionId`. Tin user đã được lưu nhưng câu fallback không được lưu thành tin assistant. Người không sở hữu run nhận `404`; người chưa xác thực nhận `401`.

## Tìm run khi mất response

Client nên tự tạo UUID `requestId` trước khi gửi và lưu lại cho đến khi nhận kết quả:

```json
{ "requestId": "b326168d-484a-472a-91e9-ad9340974994", "message": "Tư vấn size" }
```

Nếu mất response, gọi `GET /api/runs/by-request/{requestId}` với JWT của cùng tài khoản để lấy trạng thái và `runId`. Nếu request đang được lưu, tra cứu có thể tạm trả `404`; có thể thử lại. Nếu gửi lại cùng `requestId` và cùng nội dung/sessionId, backend không tạo thêm run: sau khi lượt đầu được lưu, trả `409 REQUEST_ALREADY_ACCEPTED` kèm `runId`, `sessionId`, `runStatus`. Trong khoảng rất ngắn trước khi lượt đầu được lưu, gửi lại vào cùng hội thoại đang bận có thể nhận `409 CONVERSATION_BUSY`; client có thể tra cứu lại sau. Dùng cùng ID với nội dung hoặc sessionId khác trả `409 REQUEST_ID_CONFLICT`. Các tài khoản có namespace requestId riêng. Request không có `requestId` vẫn hoạt động như cũ nhưng không có bảo đảm chống trùng này.

Khi lần gửi đầu không có `sessionId`, lần gửi lại phải tiếp tục bỏ trống `sessionId`. Tra cứu run chỉ trả trạng thái, không tự dựng lại dữ liệu cấu trúc của phản hồi chat; có thể đọc văn bản trong lịch sử hội thoại. Mỗi requestId gắn với một lượt gửi và không dùng để tự chạy lại run thất bại.

Run và tin user được tạo trong một transaction; khi thành công, trạng thái hoàn thành và tin assistant được lưu trong transaction khác. Không giữ transaction trong lúc gọi agent. Nếu ghi kết quả cuối thất bại thì không trả thành công; run có thể còn `RUNNING` cho tới khi được khôi phục sau restart.

Log dùng `runId`, `conversationId`, trạng thái và thời gian, không ghi nội dung tin nhắn hay token. Metrics nội bộ gồm số run bắt đầu, kết thúc theo trạng thái, đang hoạt động, thời gian và số request bị từ chối do bận. Metrics trong bộ nhớ có thể mất khi restart; hiện chưa expose endpoint metrics, chưa có Prometheus/Grafana. Cần thiết kế cách truy cập an toàn và bộ thu thập trước khi dùng cho giám sát dài hạn.

Đây là lát cắt chat đồng bộ; chưa có agentic loop dùng chung hoặc streaming.

## Admission

Mỗi instance mặc định giữ tối đa 10 chỗ xử lý, cấu hình bằng `FITORA_RUN_CAPACITY`. Nếu hội thoại đang bận, API trả `CONVERSATION_BUSY` trước khi xét quá tải. Nếu hết chỗ, API trả HTTP 503 với mã `RUN_OVERLOADED`, không tạo run hoặc ghi tin nhắn. Một worker chưa dừng sau timeout tiếp tục chiếm chỗ. Xem [thiết kế admission](thiet-ke-admission.md).

## Deadline và retry

Run dùng `FITORA_RUN_TIMEOUT` có thể cấu hình, mặc định `60s`. Khi hết hạn, hệ thống ghi `TIMED_OUT` và trả HTTP 504 cùng mã run và hội thoại nếu ghi thành công. Hội thoại tiếp tục báo bận cho đến khi tác vụ bị ngắt thực sự dừng. Deadline không bảo đảm provider hoặc truy vấn database dừng ngay lập tức. Xem [thiết kế deadline và retry](thiet-ke-deadline-retry.md).
