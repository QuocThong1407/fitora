<!-- CLAUDE.md -->
# FITORA Backend

Backend Spring Boot cho AI Agent thời trang cá nhân hóa. Đồ án 2, tác giả: Chuyễn, Thông. Hạn nộp: 29/12/2026.
Làm theo Spec-Driven Development: đọc `specs/` trước khi viết code, đặc tả không nói thì hỏi, không tự bịa luật.

## Kiến trúc: modular monolith (Maven multi-module)

| Module | Package | Vai trò |
|---|---|---|
| fitora-core-ai | vn.fitora.core | Khung Agent, độc lập domain. POJO thuần |
| fitora-domain-fashion | vn.fitora.fashion | Agent thời trang (Stylist, Fit Advisor, Visual Search) |
| fitora-infrastructure | vn.fitora.infrastructure | Mock/real client, JPA, Flyway, PostgreSQL |
| fitora-bootstrap | vn.fitora.bootstrap | Spring Boot main, controller, security, wiring bean |

## Luật phụ thuộc (ArchUnit ép khi `verify`, không được phá)

- core chỉ phụ thuộc `java..` và `vn.fitora.core..`. Không Spring, Jakarta, Jackson.
- fashion chỉ phụ thuộc `java..`, core, fashion. Không Spring.
- infrastructure không được phụ thuộc bootstrap.
- Bean của core/fashion được đăng ký ở bootstrap (`@Configuration`).
- Không có vòng phụ thuộc giữa các module package. Mọi class (trừ `FitoraBackendApplication`) nằm trong 4 package module.

## Lệnh (Windows, root C:\fitora)

```powershell
docker compose up -d                  # PostgreSQL + pgvector
.\mvnw -pl fitora-core-ai test        # unit test một module
.\mvnw verify                         # toàn bộ test + ArchUnit (cần Docker chạy)
```

## Cấu hình

- Java 21, Maven >= 3.10 (enforcer sẽ fail nếu khác), Spring Boot 4.1.2.
- Biến môi trường: xem `.env.example`. `.env` nằm trong `.gitignore`.
- `fitora.llm.provider`: `mock` (mặc định) | `gemini` (chưa làm).
- `fitora.security.dev-user-header=true`: tạm lấy userId từ header `X-User-Id` (JWT làm sau).

## Quy ước code

- Follow the [package organization rules in AGENTS.md](AGENTS.md#package-organization) when adding or moving source and test files.
- DTO là record. Code ngắn gọn, đặt tên tiếng Anh, comment chỉ khi cần.
- Lỗi trả JSON thống nhất qua `@RestControllerAdvice`; validate sai trả 400.
- Không nhận userId từ body request.
- Spring Boot 4: dùng package mới (vd `org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest`), không dùng import của 3.x.
- Flyway: không sửa migration đã chạy, thêm file `V<n>__*.sql` mới.
- Commit/PR ghi tác giả thật. Mỗi tính năng có test.

## Không commit

API key, mật khẩu, `.env`. Chỉ commit `.env.example` với giá trị giả (`change-me`).
