# Chạy hai backend bằng Docker Compose

`compose.yaml` chạy PostgreSQL. Thêm `compose.multi-instance.yaml` để chạy hai backend từ cùng image Java 21 phía sau reverse proxy Nginx (`nginx:1.27-alpine`). Mỗi backend dùng một ID ổn định và một cổng trên máy chạy Docker. [Cách Compose ghép nhiều file](https://docs.docker.com/compose/how-tos/multiple-compose-files/merge/)

| Service | `FITORA_INSTANCE_ID` | URL mặc định |
|---|---|---|
| `nginx` | — | `http://127.0.0.1:8082` |
| `backend-a` | `backend-a` | `http://127.0.0.1:8080` |
| `backend-b` | `backend-b` | `http://127.0.0.1:8081` |

Cấu hình Nginx ([nginx/nginx.conf](../nginx/nginx.conf)):
- Cân bằng tải `least_conn` kèm `keepalive 32`, `max_fails=2 fail_timeout=10s`.
- Tắt buffering/cache (`proxy_buffering off`, `proxy_cache off`, `proxy_request_buffering off`, `X-Accel-Buffering: no`) và tăng timeout `120s` cho `POST /api/chat/stream` (SSE).
- `client_max_body_size 8m` để không chặn upload ảnh 5MB (`POST /api/chat/image`).
- Chặn `/actuator/prometheus` tại Nginx (`403`) để bảo vệ metric nội bộ (`NFR-03`).
- Không bật `non_idempotent` trên `proxy_next_upstream` để tránh gửi lặp một `POST` đã được backend tiếp nhận.
- Backend mặc định `server.forward-headers-strategy=none`; riêng trong Compose multi-instance bật `native` vì traffic đi qua Nginx nội bộ.

Hai backend dùng cùng PostgreSQL qua địa chỉ nội bộ `postgres:5432` và cùng khóa ký JWT. Compose đợi PostgreSQL sẵn sàng rồi mới khởi động backend, và đợi cả hai backend healthy rồi mới khởi động Nginx. Health check của mỗi backend gọi `/actuator/health/readiness`, của Nginx gọi `/nginx-health`. [Thứ tự khởi động của Compose](https://docs.docker.com/compose/how-tos/startup-order/)

## Khởi động

Tạo `.env` từ [cấu hình mẫu](../.env.example) nếu chưa có. Điền mật khẩu PostgreSQL và `FITORA_JWT_SECRET` là giá trị Base64 của ít nhất 32 byte ngẫu nhiên. Dùng `FITORA_LLM_PROVIDER=mock` cho lần kiểm tra đầu. Đổi `FITORA_BACKEND_A_PORT` và `FITORA_BACKEND_B_PORT` nếu cổng mặc định đã có tiến trình sử dụng.

Chạy từ thư mục gốc repository.

```text
docker compose -f compose.yaml -f compose.multi-instance.yaml config --quiet
docker compose -f compose.yaml -f compose.multi-instance.yaml up -d --build --wait --wait-timeout 180
docker compose -f compose.yaml -f compose.multi-instance.yaml ps
```

Hai URL mặc định chỉ lắng nghe trên loopback của máy chạy Docker. Khi chạy trên VM, có thể đặt trình phát tải trên VM hoặc chuyển tiếp hai cổng qua SSH.

## Kiểm tra traffic trên cả hai backend

1. Gọi `GET /actuator/health/readiness` qua từng URL và kiểm tra `status=UP`.
2. Gọi `POST /api/auth/register` trên A. Dùng JWT trả về để gửi `POST /api/chat` với tin nhắn `hello a` trên A. Lưu `sessionId` và `runId`.
3. Dùng cùng JWT và `sessionId` để gửi `POST /api/chat` với tin nhắn `hello b` trên B. Cả hai lượt trả HTTP 200, cùng `sessionId` và hai `runId` khác nhau.
4. Gọi `GET /api/runs/{runId}` trên B với mã run do A trả về. Gọi `GET /api/conversations/{sessionId}/messages` trên B và kiểm tra thấy cả hai tin nhắn người dùng.
5. Tra hai `runId` trong `agent.runs`. Kết quả mong đợi là hai run `COMPLETED`, một thuộc `backend-a` và một thuộc `backend-b`. [OpenAPI](openapi/fitora.yaml)

Cấu hình này cấp cổng duy nhất qua Nginx (`http://127.0.0.1:8082`) và vẫn giữ hai địa chỉ loopback trực tiếp để debug/so sánh.

## Kiểm tra failover tự động qua Nginx

Chạy kịch bản PowerShell cô lập (dùng project tạm `fitora-nginx-failover` và tự dọn dẹp container/volume sau khi chạy):

```powershell
.\scripts\test-nginx-failover.ps1
```

Kịch bản xác minh 5 pha: health & chặn `/actuator/prometheus` (`403`) → phân tải đều & SSE qua Nginx (`backend-a` & `backend-b`) → dừng `backend-a` và tiếp tục cùng `sessionId` + SSE trên `backend-b` → bật lại `backend-a` và chờ hết `fail_timeout=10s` để xác nhận quay lại upstream → dọn dẹp tài nguyên tạm.

## Dừng backend

```text
docker compose -f compose.yaml -f compose.multi-instance.yaml stop backend-a backend-b
```
