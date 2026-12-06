# Chạy hai backend bằng Docker Compose

`compose.yaml` chạy PostgreSQL. Thêm `compose.multi-instance.yaml` để chạy hai backend từ cùng image Java 21. Mỗi backend dùng một ID ổn định và một cổng trên máy chạy Docker. [Cách Compose ghép nhiều file](https://docs.docker.com/compose/how-tos/multiple-compose-files/merge/)

| Service | `FITORA_INSTANCE_ID` | URL mặc định |
|---|---|---|
| `backend-a` | `backend-a` | `http://127.0.0.1:8080` |
| `backend-b` | `backend-b` | `http://127.0.0.1:8081` |

Hai backend dùng cùng PostgreSQL qua địa chỉ nội bộ `postgres:5432` và cùng khóa ký JWT. Compose đợi PostgreSQL sẵn sàng rồi mới khởi động backend. Health check của mỗi backend gọi `/actuator/health/readiness`. [Thứ tự khởi động của Compose](https://docs.docker.com/compose/how-tos/startup-order/)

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

Cấu hình này cấp hai địa chỉ trực tiếp cho trình phát tải. Khi đo tải hai instance, phân phối request vào cả hai URL và ghi lại tỉ lệ phân phối.

## Dừng backend

```text
docker compose -f compose.yaml -f compose.multi-instance.yaml stop backend-a backend-b
```
