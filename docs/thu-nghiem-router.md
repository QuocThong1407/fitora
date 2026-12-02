# Thử nghiệm router và hai agent

Chế độ `mock` dành cho kiểm tra luồng kỹ thuật. Bộ phân loại nhận một số từ khóa như `size`, `số đo`, `phối đồ`, `gợi ý`; nếu câu có cả hai nhóm, router chọn Fit Advisor. Cách này không phản ánh khả năng hiểu ngôn ngữ của Gemini. Mock embedding là dữ liệu giả, không đo độ tương đồng sản phẩm. Stylist trả lời giả lập với danh sách outfit rỗng; Fit Advisor có thể hỏi lại hoặc báo thiếu dữ liệu tùy sản phẩm, bảng size và hồ sơ đang có.

## Chạy local

1. Tạo `.env` từ `.env.example` nếu chưa có, thiết lập mật khẩu database local, `FITORA_LLM_PROVIDER=mock` và `FITORA_DEV_USER_HEADER=true`.
2. Chạy `.\scripts\dev.ps1 db-up`, sau đó `.\scripts\dev.ps1 run`. Chỉ dùng development header trong môi trường local đáng tin cậy.
3. Trong database local, tạo thủ công user mẫu sau khi migration chạy. Lệnh dưới chỉ dành cho môi trường phát triển; giá trị mật khẩu `!` không phải mật khẩu đăng nhập:

```sql
INSERT INTO agent.users (id, email, password_hash)
VALUES ('11111111-1111-1111-1111-111111111111', 'dev-user@example.invalid', '!')
ON CONFLICT (id) DO NOTHING;
```

4. Tại PowerShell khác, gọi API (thay cổng nếu đã cấu hình khác):

```powershell
$headers = @{ 'X-User-Id' = '11111111-1111-1111-1111-111111111111' }
$body = @{ message = 'Gợi ý phối đồ đi chơi' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/chat' -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

Trường `agent` dự kiến là `fashion-stylist`. Đổi `message` thành `Tư vấn size áo` hoặc `Phối đồ và tư vấn size` để kiểm tra `fit-advisor`; câu `Xin chào` nhận câu hỏi làm rõ từ `router`. Đây là hướng dẫn dự kiến từ code; kết quả thực tế phụ thuộc dữ liệu database và cấu hình local.

Để hỏi tiếp trong cùng hội thoại, gửi `sessionId` từ response trước cùng `message` mới. Tin nhắn được lưu trong `agent.messages`; người dùng khác không thể tiếp tục hội thoại bằng cùng ID. ID chưa có hoặc không thuộc user trả 404. Không gửi `sessionId` sẽ tạo hội thoại mới. Phiên đồng bộ hiện lưu tin nhắn user trước khi gọi agent và lưu câu trả lời sau đó; lỗi giữa chừng có thể để lại tin nhắn user mà chưa có câu trả lời.

**Thay đổi hợp đồng:** phiên bản cũ chấp nhận `sessionId` bất kỳ và header dev không cần tài khoản trong database. Phiên bản lưu hội thoại yêu cầu tài khoản đã tồn tại; `sessionId` do client gửi phải thuộc hội thoại đã được tạo trước đó. Client cần bắt đầu lượt đầu không có `sessionId`, sau đó dùng ID server trả về. Chưa có API liệt kê hội thoại hoặc đọc lịch sử trực tiếp.

## Kiểm tra Gemini thật

Đặt `GEMINI_API_KEY` trong `.env` local và `FITORA_LLM_PROVIDER=gemini`, rồi khởi động lại ứng dụng. Không đưa khóa vào Git hay gửi qua chat. Chạy lại các câu trên và kiểm tra lựa chọn agent, lỗi provider và phản hồi. Gemini có thể hiểu sai hoặc không tuân theo chỉ dẫn; đặc biệt cần thử câu vừa hỏi size vừa phối đồ. Nếu dữ liệu sản phẩm được tạo bằng mock embedding, không dùng kết quả truy xuất đó để đánh giá chất lượng Gemini embedding.

## Kiểm thử contract API

Chạy `.\scripts\dev.ps1 verify` khi Docker Desktop hoạt động. Bài kiểm tra `OpenApiContractIT` gọi HTTP thật tới ứng dụng và đối chiếu status, content type cùng schema response trong `docs/openapi/fitora.yaml`, với PostgreSQL Testcontainers và provider mock. Maven Failsafe cũng chạy test này trong CI. Test sử dụng thư viện JSON Schema ở phạm vi test, không bổ sung dependency cho runtime. Các trường hợp đã kiểm tra không bao phủ mọi đầu vào và không kiểm tra Gemini thật.
