# Theo dõi lượt chạy chat

Mỗi lượt chat được tiếp nhận tạo một `runId`. Response thành công của `POST /api/chat` có thêm trường `runId`; các trường cũ vẫn được giữ. Client dùng JWT của chủ hội thoại để gọi `GET /api/runs/{runId}`.

Trạng thái gồm `RUNNING`, `COMPLETED`, `FAILED`, `TIMED_OUT` và `INTERRUPTED`. Khi khởi động, instance đánh dấu các run `RUNNING` mang ID của mình và các run cũ chưa có ID thành `INTERRUPTED`, không tự chạy lại.

## Định danh instance và phục hồi

`FITORA_INSTANCE_ID` mặc định là `default` cho cấu hình một instance. Khi nhiều backend dùng chung PostgreSQL, mỗi instance phải có ID riêng, ổn định qua các lần khởi động lại (ví dụ `backend-1`, `backend-2`); ID dài từ 1 đến 100 ký tự và không có khoảng trắng ở đầu hoặc cuối. PostgreSQL giữ một advisory lock cho ID trong suốt phiên kết nối. Nếu một backend khác đang giữ cùng ID, ứng dụng mới từ chối khởi động trước khi phục hồi run. Sau khi backend cũ dừng và kết nối khóa được đóng, backend có thể khởi động lại với cùng ID và phục hồi run của mình. Khóa giữ một kết nối trong pool trong suốt thời gian ứng dụng chạy.

Advisory lock chỉ tồn tại khi phiên PostgreSQL giữ khóa còn hoạt động. Tiến trình chạy qua `main` theo dõi kết nối giữ khóa mỗi 2 giây; khi kiểm tra thất bại, ứng dụng đánh dấu readiness từ chối traffic và bắt đầu dừng, với dừng cưỡng bức sau 5 giây nếu shutdown bị treo. Các transaction run kiểm tra generation của instance trong database; sau khi instance mới tiếp quản generation, transaction của instance cũ bị từ chối. Các transaction đã hoàn thành trước khi tiếp quản vẫn có thể đã commit. Kết quả commit có thể không xác định khi mất kết nối; client dùng requestId hoặc runId để tra cứu khi có thể.

PostgreSQL giải phóng các khóa theo hội thoại khi phiên giữ khóa kết thúc. Trong khoảng chờ phát hiện mất phiên, worker hoặc lời gọi bên ngoài có thể tiếp tục chạy. Các backend phục vụ chat trên cùng database cần cùng hỗ trợ khóa hội thoại. Khi phục hồi các run cũ có ID null, các tiến trình từ phiên bản cũ phải đã dừng xử lý run. Watchdog hiện được thiết lập trong entry point `main`.

Khi phát hiện mất session, runtime ngừng tiếp nhận run mới và gửi lệnh ngắt các worker đã đăng ký. API chat có thể trả HTTP 503 `INSTANCE_UNAVAILABLE` hoặc mất kết nối khi tiến trình dừng. Instance thay thế cùng ID đánh dấu các run còn `RUNNING` thành `INTERRUPTED`. Lệnh ngắt worker không bảo đảm dịch vụ bên ngoài dừng ngay.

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

### Quan sát tool runtime

- `fitora.tools.attempts` đếm kết quả xử lý đề xuất gọi tool và lượt bị từ chối do agent không được cấp tool. Các nhãn là `tool` và `outcome`. Ví dụ trạng thái gồm `COMPLETED`, `FORBIDDEN`, `UNKNOWN_TOOL`, `INVALID_INPUT`, `INVALID_OUTPUT`, `EXECUTION_FAILED`, `TIMED_OUT` và `CANCELLED`.
- `fitora.tools.execution.duration` chỉ đo thời gian bên trong hàm thực thi tool. Số mẫu timer là số lượt đã thực thi, gồm cả lượt trả lỗi. Retry request Gemini và phản hồi hỏi làm rõ không tăng bộ đếm tool. Một tool bị kẹt chỉ ghi thời gian khi worker thoát khỏi hàm thực thi.
- Log `tool_finished` nối với `run_finished` qua `runId`. ID này chỉ nằm trong log. Telemetry dùng tên tool đã đăng ký hoặc giá trị cố định `unknown` và `none`. Nội dung hội thoại, tên tool lạ do model trả về, tham số và kết quả thô đều nằm ngoài telemetry.

Đây là lát cắt chat đồng bộ; chưa có agentic loop dùng chung hoặc streaming.

## Admission

Mỗi instance mặc định giữ tối đa 10 chỗ xử lý, cấu hình bằng `FITORA_RUN_CAPACITY`. Backend giữ advisory lock theo hội thoại trên phiên PostgreSQL đang giữ định danh instance. Nếu hội thoại bận trên bất kỳ backend nào dùng chung database, API trả HTTP 409 `CONVERSATION_BUSY` trước khi xét quá tải. Nếu hết chỗ, API trả HTTP 503 `RUN_OVERLOADED`. Hai phản hồi từ chối này không tạo run hoặc ghi tin nhắn.

Khóa hội thoại và chỗ xử lý được nhả sau khi phần xử lý request và worker đều kết thúc. Trạng thái `TIMED_OUT` vẫn được lưu và trả về ngay cả khi worker chưa thoát. Khóa dùng phiên PostgreSQL đã có sẵn và không giữ transaction mở trong lúc gọi provider. Xem [thiết kế admission](thiet-ke-admission.md).

Chat ảnh chỉ kiểm tra định dạng và băm nội dung trước admission. Worker đã qua admission gọi embedding trong deadline của run. Nếu embedding lỗi, API giữ HTTP 503 `IMAGE_EMBEDDING_FAILED` và lưu run `FAILED`. Client đã gửi `requestId` có thể dùng mã này để tra cứu.

## Deadline và retry

Run dùng `FITORA_RUN_TIMEOUT` có thể cấu hình, mặc định `60s`. Khi hết hạn, hệ thống ghi `TIMED_OUT` và trả HTTP 504 cùng mã run và hội thoại nếu ghi thành công. Hội thoại tiếp tục báo bận cho đến khi tác vụ bị ngắt thực sự dừng. Deadline không bảo đảm provider hoặc truy vấn database dừng ngay lập tức. Xem [thiết kế deadline và retry](thiet-ke-deadline-retry.md).

## Streaming lượt chat (`POST /api/chat/stream`)

Endpoint `POST /api/chat/stream` triển khai luồng SSE (`text/event-stream`) theo [ADR 0002](adr/0002-streaming-turns-and-single-instance-mvp.md) và `FR-13`, song song với `POST /api/chat` JSON hiện tại. `POST /api/chat/image` vẫn giữ nguyên phản hồi JSON ở lát cắt này.

- **Admission trước khi mở stream:** Xác thực JWT, kiểm tra quyền sở hữu hội thoại, chống trùng `requestId`, giữ khóa `CONVERSATION_BUSY` (ưu tiên hơn overload) và `Semaphore` capacity đều chạy đồng bộ trước khi tạo `SseEmitter`. Mọi lỗi pre-stream trả HTTP `application/problem+json` hoặc `ApiError` giống `/api/chat` mà không tạo run, ghi tin nhắn hay gọi provider/tool.
- **Sự kiện SSE có thứ tự:** `run_started` -> `progress` (`routing`, `tool_running`, `generating`) -> `content` (`sequence` tăng dần, chỉ phát nội dung đã kiểm chứng) -> một terminal event duy nhất (`completed`, `failed`, hoặc `timed_out`). Với `CatalogStylistAgent`, bước `content` phát tóm tắt kết quả catalog đã validate trước, sau đó phát gợi ý sản phẩm đã đối chiếu catalog. Sự kiện `completed` chỉ được phát **sau khi** PostgreSQL commit xong tin assistant và trạng thái `COMPLETED`.
- **Ngắt kết nối client (Finish & Persist):** Khi client đóng kết nối sớm, `SseRunEventSink` dừng ghi SSE mà không ném lỗi, tăng counter `fitora.runs.stream.disconnected`, và worker vẫn chạy tiếp trong `RunDeadline` để lưu kết quả cuối vào database (tra cứu lại qua `GET /api/runs/{runId}`, `GET /api/runs/by-request/{requestId}` và lịch sử hội thoại). Khóa hội thoại V14 và slot capacity chỉ được nhả khi cả luồng xử lý run và worker đều kết thúc.
- **Quan sát:** `RunMonitoring` ghi `fitora.runs.stream.first_event` (thời gian tới `run_started`), `fitora.runs.stream.first_content` (thời gian tới chunk `content` đầu tiên) và `fitora.runs.stream.disconnected`, không gắn nhãn high-cardinality (`userId`, `conversationId`, `runId`). Header phản hồi đặt `Cache-Control: no-cache` và `X-Accel-Buffering: no`. Chi tiết schema nằm trong [OpenAPI](openapi/fitora.yaml).
