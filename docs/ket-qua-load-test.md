# Kết quả load test và cache (hai backend)

Tác giả: Chuyễn. Reviewer: Thông. Ngày: 20/12/2026.
Phiên bản code: develop `1df9052`.

## Cách chạy

Bật hai backend: `docker compose -f compose.yaml -f compose.multi-instance.yaml up -d --build --wait`.
Chạy `scripts/loadtest.ps1 -Requests 200 -Distinct 10`. Script đăng ký một người dùng, gửi 200 lượt chat luân phiên backend-a và backend-b, chỉ dùng 10 câu khác nhau lặp lại.

## Điều kiện đo

- Provider mock (không gọi Gemini thật).
- Một client chạy tuần tự, không có tải đồng thời.
- Catalog tool tắt (`FITORA_TOOLS_CATALOG_ENABLED=false`), nên Stylist chạy bản có gọi embedding.

## Kết quả

| Backend | Số request HTTP 200 | p50 | p95 |
|---|---|---|---|
| backend-a | 100 | 38 ms | 57 ms |
| backend-b | 100 | 37 ms | 55 ms |

Không có mã lỗi nào trong 200 request.

Embedding cache (log `embedding_cache` của từng backend): sau 100 lần gọi mỗi backend có 95 hit, 5 miss, 0 lỗi, hit rate 0,95. Tổng cả cụm có 10 miss cho 10 câu khác nhau, tức mỗi câu chỉ gọi nguồn một lần. Điều này phù hợp với cache dùng chung giữa hai backend.

## Giới hạn

- Hit rate 0,95 là kết quả của kịch bản cố ý lặp 10 câu. Không phải hit rate của người dùng thật.
- p95 đo với mock và một client tuần tự. Chưa phải p95 của Gemini thật hay của nhiều session đồng thời, nên chưa dùng để kết luận ngưỡng 5000 ms cho endpoint AI.
- Chưa đo hit rate của cache catalog.

## Coverage (JaCoCo, cùng phiên bản code)

Line 80,1% (1958/2443), branch 67,9% (828/1219). Module infrastructure 58,9% do `ai.evaluation` (các runner chạy tay) có 0%.