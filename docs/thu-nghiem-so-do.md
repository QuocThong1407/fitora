# API cập nhật số đo

`PATCH /api/users/me/measurements` cập nhật số đo của chính người dùng đã xác thực. User phải tồn tại trong `agent.users`; môi trường local có thể tạo user mẫu thủ công theo [hướng dẫn router](thu-nghiem-router.md). Header `X-User-Id` chỉ được dùng khi bật chế độ phát triển và không thay thế đăng nhập thật.

Các trường hỗ trợ: `heightCm`, `weightKg`, `bustCm`, `waistCm`, `hipCm`. Các số đo chiều dài dùng cm; cân nặng dùng kg. Gửi ít nhất một trường; trường không gửi được giữ nguyên, gửi `null` để xóa. Giá trị số lớn hơn 0, tối đa 9999,9 và có tối đa một chữ số thập phân. Các khoảng này chỉ là giới hạn dữ liệu đã chốt, không đánh giá tính phù hợp về mặt y tế hay thời trang.

Ví dụ chạy trong PowerShell sau khi khởi động ứng dụng local:

```powershell
$headers = @{ 'X-User-Id' = '11111111-1111-1111-1111-111111111111' }
$body = '{"heightCm": 170.5, "weightKg": 60, "waistCm": null}'
Invoke-RestMethod -Method Patch -Uri 'http://localhost:8080/api/users/me/measurements' -Headers $headers -ContentType 'application/json; charset=utf-8' -Body $body
```

Response `200` trả về cả năm số đo sau cập nhật; trường chưa có dữ liệu là `null`. Request không hợp lệ trả `400`, chưa xác thực trả `401`, user không có bản ghi trả `403`. Không truyền user ID trong body: các trường không được hỗ trợ sẽ bị từ chối. Dữ liệu được ghi vào `fashion.user_profiles`, nên Fit Advisor đọc qua `MeasurementProvider` hiện có.

Chạy `.\scripts\dev.ps1 verify` với Docker để kiểm tra tích hợp PostgreSQL và contract response. API này chưa cung cấp đăng ký, đăng nhập JWT hay API đọc hồ sơ riêng.
