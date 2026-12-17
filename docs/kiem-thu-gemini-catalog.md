# Chạy lại bộ kiểm thử tiếng Việt cho Gemini và catalog

Trình chạy gửi chat có xác thực qua API của FITORA, gọi Gemini thật và dùng PostgreSQL thử nghiệm do Testcontainers tạo. Mỗi ca bắt đầu hội thoại mới. Các lượt trong ca hỏi tiếp giữ cùng `sessionId`. Trình chạy bật catalog tool riêng cho test và dùng dữ liệu mẫu cố định. [Dữ liệu kiểm thử](../fitora-bootstrap/src/test/resources/eval/gemini-catalog-vi.json)

## Chạy bộ ca

Cần JDK 21, Docker Linux engine và `GEMINI_API_KEY` trong file `.env` ở thư mục gốc hoặc trong môi trường của tiến trình. Chạy từ thư mục gốc bằng PowerShell.

```powershell
.\scripts\dev.ps1 eval-gemini-catalog
```

Lệnh trên dùng model chat trong cấu hình hiện tại. Dùng `-GeminiModel` để đối chiếu model khác và `-GeminiCase` để giới hạn ca cần gọi provider. Ví dụ, chỉ so sánh câu mơ hồ với Hydrogen.

```powershell
.\scripts\dev.ps1 eval-gemini-catalog -GeminiModel gemini-4-hydrogen -GeminiCase goi-y-do-di-lam
```

Bộ ca này chỉ gọi Gemini thật khi chạy hành động trên. `dev.ps1 test` và `dev.ps1 verify` vẫn dùng bộ kiểm thử thông thường. Mỗi lần chạy live sử dụng hạn mức của project Gemini.

## Đọc kết quả

| Ca | Điều cần kiểm tra |
|---|---|
| `thu-hep-ngan-sach` | Lượt đầu trả áo sơ mi trong ngân sách 300.000 VND, có cả hàng hết tồn. Lượt sau giữ loại sản phẩm, hạ ngân sách xuống 250.000 VND và giữ sản phẩm có giá đúng ngưỡng. |
| `khong-co-ket-qua` | Catalog tool chạy một lần, danh sách sản phẩm rỗng và run vẫn `COMPLETED`. |
| `uu-tien-tu-van-size` | Câu hỏi vừa hỏi size vừa hỏi phối đồ được định tuyến về Fit Advisor. Catalog tool của Stylist không chạy. |
| `goi-y-do-di-lam` | Stylist hỏi đúng một câu về loại sản phẩm và không gọi catalog tool. |

Ở lượt có danh sách sản phẩm kỳ vọng, bộ ca yêu cầu câu trả lời có gợi ý khớp tên, giá và tồn kho của một sản phẩm trong kết quả `search_catalog`. Khi có hàng còn tồn, gợi ý phải chọn sản phẩm còn hàng. Chỉ trả danh sách mà thiếu gợi ý sẽ bị chấm `FAIL`, vì kết quả đó chưa chứng minh Gemini đã chọn sản phẩm ở bước sau tool.

Mỗi lượt in một dòng JSON bắt đầu bằng `catalog_eval`, gồm model, ca và lượt, mã HTTP, agent, `runId`, trạng thái run, sản phẩm, log tool và độ trễ của `POST /api/chat`. `PASS` là đạt kỳ vọng cố định, `OBSERVED` là ca ghi nhận hành vi và `FAIL` là lượt có kết quả sai kỳ vọng. Với một lượt sai kỳ vọng, trình chạy bỏ qua lượt hỏi tiếp phụ thuộc, chạy các ca độc lập còn lại rồi báo build thất bại. Báo cáo Maven nằm trong `fitora-bootstrap/target/failsafe-reports/`.
