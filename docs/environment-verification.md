# Kiểm chứng môi trường foundation

Ngày kiểm tra: 27/10/2026, múi giờ Asia/Saigon.

## Kết quả

| Hạng mục | Kết quả thực tế |
| --- | --- |
| JDK | Oracle JDK 21.0.6; javac 21.0.6 |
| Maven Wrapper | Maven 3.10.0, chạy bằng JDK 21 |
| Spring Boot | 4.1.2 |
| Git | 2.47.1.windows.1 |
| Docker Engine | 29.9.2, Linux containers |
| Docker Compose | v5.6.1 |
| PostgreSQL | Image postgres:17.11-bookworm đã tải và chạy thành công |
| Compose database | fitora-postgres-1: running, healthy |
| Architecture tests | 6 passed, 0 failures/errors/skipped |
| Security tests | 2 passed, 0 failures/errors/skipped |
| PostgreSQL integration tests | 3 passed, 0 failures/errors/skipped |
| Toàn bộ reactor | BUILD SUCCESS với clean verify |
| Executable JAR + profile local | Khởi động được, đọc .env và kết nối database Compose |
| Health HTTP | 200, status UP |
| Anonymous application API | 401 |
| Flyway local database | V1 create module schemas: success |
| Git ignore | .env, .local logs và target artifacts đã được bỏ qua |

## Các lệnh đã thực hiện

Từ thư mục root fitora-backend:

```powershell
.\scripts\dev.ps1 doctor
.\scripts\dev.ps1 db-up
.\scripts\dev.ps1 verify
```

Lệnh verify chạy Maven với:
`-s .mvn/settings.xml -B -ntp clean verify`.

Đã chạy thêm executable JAR với profile local trên một cổng tạm để xác nhận
cấu hình local thực tế, rồi dừng tiến trình ứng dụng kiểm tra.
PostgreSQL Compose vẫn được giữ chạy để tiếp tục phát triển.

## Phạm vi kiểm chứng

- Integration test dùng PostgreSQL tạm do Testcontainers quản lý, tách khỏi database local.
- Flyway tạo schemas agent/fashion; validate và chạy migrate lần hai không áp dụng lại V1.
- HTTP health/readiness và việc chặn anonymous API được kiểm tra qua HTTP thật.
- JAR local đọc mật khẩu từ .env; không đưa secret vào tài liệu hoặc Git.
- Lỗi Docker Engine/socket trước đó không còn xuất hiện trong lần kiểm tra này
  sau khi người dùng khởi động lại Docker.
- Không cần sửa source để xử lý lỗi Docker trước đó.
- Unit/architecture tests chưa chứng minh nghiệp vụ Agent; core/fashion hiện là skeleton.
- Chưa chạy workflow trên GitHub; workflow sẽ được kiểm chứng sau lần push đầu.
- Chưa thực hiện load test hoặc xác nhận production readiness.
- Maven/JVM có cảnh báo Mockito tự gắn Java agent trên JDK 21; không làm thất bại tests.

## Lặp lại

```powershell
.\scripts\dev.ps1 verify
.\scripts\dev.ps1 run
```

Chạy lệnh trên máy bình thường không cần quyền Administrator nếu tài khoản có quyền
truy cập Docker và Maven cache. Khi thực hiện trong sandbox của công cụ, cần cấp quyền
truy cập Docker named pipe/cache bên ngoài sandbox.

