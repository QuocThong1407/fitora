# Thử nghiệm router và hai agent

Chế độ `mock` dành cho kiểm tra luồng kỹ thuật. Bộ phân loại nhận một số từ khóa như `size`, `số đo`, `phối đồ`, `gợi ý`; nếu câu có cả hai nhóm, router chọn Fit Advisor. Cách này không phản ánh khả năng hiểu ngôn ngữ của Gemini. Mock embedding là dữ liệu giả, không đo độ tương đồng sản phẩm. Stylist trả lời giả lập với danh sách outfit rỗng; Fit Advisor có thể hỏi lại hoặc báo thiếu dữ liệu tùy sản phẩm, bảng size và hồ sơ đang có.

## Chạy local

1. Tạo `.env` từ `.env.example` nếu chưa có, thiết lập mật khẩu database local, `FITORA_LLM_PROVIDER=mock` và `FITORA_DEV_USER_HEADER=true`.
2. Chạy `.\scripts\dev.ps1 db-up`, sau đó `.\scripts\dev.ps1 run`. Chỉ dùng development header trong môi trường local đáng tin cậy.
3. Tại PowerShell khác, gọi API (thay cổng nếu đã cấu hình khác):

```powershell
$headers = @{ 'X-User-Id' = '11111111-1111-1111-1111-111111111111' }
$body = @{ message = 'Gợi ý phối đồ đi chơi' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/chat' -Headers $headers -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

Trường `agent` dự kiến là `fashion-stylist`. Đổi `message` thành `Tư vấn size áo` hoặc `Phối đồ và tư vấn size` để kiểm tra `fit-advisor`; câu `Xin chào` nhận câu hỏi làm rõ từ `router`. Đây là hướng dẫn dự kiến từ code; kết quả thực tế phụ thuộc dữ liệu database và cấu hình local.

## Kiểm tra Gemini thật

Đặt `GEMINI_API_KEY` trong `.env` local và `FITORA_LLM_PROVIDER=gemini`, rồi khởi động lại ứng dụng. Không đưa khóa vào Git hay gửi qua chat. Chạy lại các câu trên và kiểm tra lựa chọn agent, lỗi provider và phản hồi. Gemini có thể hiểu sai hoặc không tuân theo chỉ dẫn; đặc biệt cần thử câu vừa hỏi size vừa phối đồ. Nếu dữ liệu sản phẩm được tạo bằng mock embedding, không dùng kết quả truy xuất đó để đánh giá chất lượng Gemini embedding.
