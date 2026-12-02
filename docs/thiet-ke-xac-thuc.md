# Đăng ký, đăng nhập và JWT

Đăng ký bằng email và mật khẩu, chưa xác minh email. Email được so sánh không phân biệt chữ hoa, chữ thường. Mật khẩu có ít nhất 8 ký tự và tối đa 72 byte UTF-8; mật khẩu được lưu dưới dạng BCrypt. Đăng ký thành công trả token ngay. Catalog vẫn công khai; chat và số đo yêu cầu access token.

Access token là JWT có thời hạn tối đa 15 phút. Refresh token có thời hạn 7 ngày tính từ lúc đăng nhập hoặc đăng ký, được đổi mỗi lần gia hạn và không kéo dài thời hạn của phiên. Có thể đăng nhập trên nhiều thiết bị; đăng xuất thu hồi phiên tương ứng và access token của phiên đó. Refresh token chỉ lưu dưới dạng hash trong database. Token cũ không dùng lại được sau khi gia hạn; hiện chưa tự động thu hồi phiên mới khi phát hiện token cũ bị dùng lại.

## Cấu hình và thử local

Tạo `.env` từ `.env.example`, đặt mật khẩu database và `FITORA_JWT_SECRET` là khóa bí mật Base64 chứa ít nhất 32 byte ngẫu nhiên. Có thể tạo một khóa trên máy của bạn bằng PowerShell:

```powershell
[Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
```

Đặt kết quả vào `.env`, giữ bí mật và không đưa vào Git. Ứng dụng sẽ không khởi động nếu khóa thiếu hoặc không hợp lệ. Chạy `.\scripts\dev.ps1 db-up` và `.\scripts\dev.ps1 run`, sau đó ở PowerShell khác:

```powershell
$body = @{ email = 'demo@example.com'; password = 'matkhau-demo'; displayName = 'Demo' } | ConvertTo-Json
$tokens = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/auth/register' -ContentType 'application/json' -Body $body
$headers = @{ Authorization = "Bearer $($tokens.accessToken)" }
```

Nếu email đã đăng ký, dùng `POST /api/auth/login` với `email` và `password` để lấy `$tokens`. Gửi `$headers` khi gọi chat hoặc API số đo. Khi access token hết hạn, gửi refresh token và lưu lại **cả hai token mới**:

```powershell
$body = @{ refreshToken = $tokens.refreshToken } | ConvertTo-Json
$tokens = Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/auth/refresh' -ContentType 'application/json' -Body $body
$headers = @{ Authorization = "Bearer $($tokens.accessToken)" }
```

Đăng xuất phiên hiện tại bằng `POST /api/auth/logout` với JSON `{ "refreshToken": "..." }`; thành công trả `204`. Refresh token được truyền trong body, không đặt vào URL. Định dạng chi tiết và lỗi được mô tả trong [OpenAPI](openapi/fitora.yaml). `X-User-Id` không còn xác thực: client cũ cần chuyển sang Bearer token. Các user mẫu cũ có `password_hash` là `!` không đăng nhập được bằng mật khẩu; hãy đăng ký tài khoản mới.

Migration V8 thêm bảng phiên và ràng buộc email không phân biệt hoa thường. Nếu database cũ có hai email chỉ khác cách viết hoa, migration sẽ dừng; cần đối chiếu và xử lý các tài khoản trùng trước khi chạy lại, không tự động xóa dữ liệu.

Đây là phạm vi demo: chưa có xác minh email, giới hạn số lần thử đăng nhập hoặc cơ chế thu hồi cả chuỗi khi refresh token bị lộ. Client phải bảo vệ token; với ứng dụng trình duyệt cần thiết kế lưu trữ và chống XSS phù hợp trước khi triển khai thực tế.
