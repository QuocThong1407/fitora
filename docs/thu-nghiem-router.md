# Thử nghiệm router và hai agent

Chế độ `mock` dành cho kiểm tra luồng kỹ thuật. Bộ phân loại nhận một số từ khóa như `size`, `số đo`, `phối đồ`, `gợi ý`; nếu câu có cả hai nhóm, router chọn Fit Advisor. Cách này không phản ánh khả năng hiểu ngôn ngữ của Gemini. Mock embedding là dữ liệu giả, không đo độ tương đồng sản phẩm. Stylist trả lời giả lập với danh sách outfit rỗng; Fit Advisor có thể hỏi lại hoặc báo thiếu dữ liệu tùy sản phẩm, bảng size và hồ sơ đang có.

## Chạy local

1. Cấu hình và đăng ký tài khoản theo [hướng dẫn xác thực](thiet-ke-xac-thuc.md), đặt `FITORA_LLM_PROVIDER=mock`.
2. Chạy `.\scripts\dev.ps1 db-up`, sau đó `.\scripts\dev.ps1 run`.
3. Tại PowerShell khác, đăng ký hoặc đăng nhập để lấy `$tokens`, rồi gọi API (thay cổng nếu đã cấu hình khác):

```powershell
$headers = @{ Authorization = "Bearer $($tokens.accessToken)" }
$body = @{ message = 'Gợi ý phối đồ đi chơi' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/chat' -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

Trường `agent` dự kiến là `fashion-stylist`. Đổi `message` thành `Tư vấn size áo` hoặc `Phối đồ và tư vấn size` để kiểm tra `fit-advisor`; câu `Xin chào` nhận câu hỏi làm rõ từ `router`. Đây là hướng dẫn dự kiến từ code; kết quả thực tế phụ thuộc dữ liệu database và cấu hình local.

Để hỏi tiếp trong cùng hội thoại, gửi `sessionId` từ response trước cùng `message` mới. Tin nhắn được lưu trong `agent.messages`; người dùng khác không thể tiếp tục hội thoại bằng cùng ID. ID chưa có hoặc không thuộc user trả 404. Không gửi `sessionId` sẽ tạo hội thoại mới. Phiên đồng bộ hiện lưu tin nhắn user trước khi gọi agent và lưu câu trả lời sau đó; lỗi giữa chừng có thể để lại tin nhắn user mà chưa có câu trả lời.

**Thay đổi hợp đồng:** client cần gửi Bearer access token thay cho `X-User-Id` và bắt đầu lượt đầu không có `sessionId`, sau đó dùng ID server trả về.

## Xem hội thoại và lịch sử

Sau khi đăng nhập và tạo `$headers` như trên, gọi:

```powershell
$page = Invoke-RestMethod -Uri 'http://localhost:8080/api/conversations?limit=20' -Headers $headers
$conversationId = $page.items[0].id
$messages = Invoke-RestMethod -Uri "http://localhost:8080/api/conversations/$conversationId/messages?limit=20" -Headers $headers
```

Danh sách xếp hội thoại theo hoạt động gần nhất. Trang tin nhắn đầu lấy 20 tin gần nhất, hiển thị từ cũ đến mới. Khi `nextCursor` khác null, gửi giá trị đó trong query `cursor` để tải trang sau hoặc các tin cũ hơn tương ứng. `limit` từ 1 đến 100. Danh sách hội thoại có thể đổi vị trí trong lúc phân trang khi có tin mới; client nên loại trùng theo ID. Hội thoại không thuộc người dùng hoặc không tồn tại trả 404. Lịch sử chỉ bao gồm văn bản user và assistant đã lưu; dữ liệu cấu trúc của phản hồi chat chưa được lưu.

## Kiểm tra Gemini thật

Đặt `GEMINI_API_KEY` trong `.env` local và `FITORA_LLM_PROVIDER=gemini`, rồi khởi động lại ứng dụng. Không đưa khóa vào Git hay gửi qua chat. Chạy lại các câu trên và kiểm tra lựa chọn agent, lỗi provider và phản hồi. Gemini có thể hiểu sai hoặc không tuân theo chỉ dẫn; đặc biệt cần thử câu vừa hỏi size vừa phối đồ. Nếu dữ liệu sản phẩm được tạo bằng mock embedding, không dùng kết quả truy xuất đó để đánh giá chất lượng Gemini embedding.

## Kiểm thử contract API

Chạy `.\scripts\dev.ps1 verify` khi Docker Desktop hoạt động. Bài kiểm tra `OpenApiContractIT` gọi HTTP thật tới ứng dụng và đối chiếu status, content type cùng schema response trong `docs/openapi/fitora.yaml`, với PostgreSQL Testcontainers và provider mock. Maven Failsafe cũng chạy test này trong CI. Test sử dụng thư viện JSON Schema ở phạm vi test, không bổ sung dependency cho runtime. Các trường hợp đã kiểm tra không bao phủ mọi đầu vào và không kiểm tra Gemini thật.
