# Runbook triển khai Ubuntu VM & đo tải với k6

Tài liệu này hướng dẫn dựng đầy đủ cụm FITORA (**PostgreSQL 16 + pgvector**, **`backend-a`**, **`backend-b`**, **Nginx**, **Prometheus**, **Grafana**) trên máy ảo **Ubuntu 24.04 LTS** từ đầu và chạy bộ kiểm thử tải **`k6`** để thu thập bằng chứng cho `OBJ-05`, `OBJ-06`, `NFR-01`, `NFR-02`, `NFR-04`, `AC-05`.

---

## 1. Cấu hình máy ảo tham chiếu

Theo đề xuất trong [REQUIREMENTS.md](REQUIREMENTS.md#proposed-performance-baseline):
- Hệ điều hành: **Ubuntu 24.04 LTS** (tối thiểu `2 vCPU / 4 GiB RAM / 20 GiB SSD`; khuyến nghị `4 vCPU / 8 GiB RAM` nếu chạy kèm Prometheus + Grafana + k6 trên cùng VM).
- Khi benchmark chính thức (`AC-05`), ưu tiên chạy `k6` từ **một máy/VM riêng** để tránh giành CPU với backend và PostgreSQL.

---

## 2. Cài đặt Docker Engine & Compose trên Ubuntu

```bash
sudo apt-get update
sudo apt-get install -y ca-certificates curl git openssl
curl -fsSL https://get.docker.com | sudo sh
sudo usermod -aG docker "$USER"
newgrp docker

docker --version
docker compose version
```

---

## 3. Cấu hình tường lửa (UFW) — giữ kín cổng nội bộ (`NFR-03`)

Chỉ mở SSH (`22`) và cổng reverse proxy công khai nếu cần truy cập từ ngoài; **không** mở cổng PostgreSQL (`5432`), Prometheus (`9090`), Grafana (`3000`) hay cổng quản trị Spring (`8081`) ra Internet.

```bash
sudo ufw allow OpenSSH
sudo ufw enable
sudo ufw status
```

Trên máy cá nhân, dùng **SSH tunnel** để xem Grafana và Prometheus:

```bash
ssh -L 3000:127.0.0.1:3000 -L 9090:127.0.0.1:9090 -L 8082:127.0.0.1:8082 <user>@<vm-ip>
```

---

## 4. Lấy mã nguồn và tạo file `.env`

```bash
git clone https://github.com/QuocThong1407/fitora.git
cd fitora
git checkout develop
git rev-parse --short HEAD   # Ghi lại Git SHA vào bảng kết quả benchmark
```

Tạo `.env` từ mẫu [`.env.example`](../.env.example) (tuyệt đối không commit `.env`):

```bash
cp .env.example .env
```

Sinh khóa bí mật ngẫu nhiên và cập nhật vào `.env`:

```bash
openssl rand -base64 32   # dán vào FITORA_JWT_SECRET
openssl rand -hex 16     # dán vào FITORA_DB_PASSWORD
openssl rand -hex 16     # dán vào GRAFANA_ADMIN_PASSWORD
```

Các biến quan trọng khi **đo tải lặp lại với provider giả lập**:
- `FITORA_LLM_PROVIDER=mock`
- `FITORA_MOCK_LLM_DELAY_MS=200` (độ trễ cố định 200 ms mỗi lời gọi LLM giả lập theo [REQUIREMENTS.md](REQUIREMENTS.md#proposed-performance-baseline))
- `FITORA_RATE_LIMIT_ENABLED=false` (chỉ tắt trong phiên benchmark năng lực backend; **bật lại `true`** khi vận hành hoặc kiểm thử bảo vệ API)
- `FITORA_RUN_CAPACITY=10`
- `FITORA_DB_POOL_SIZE=16`

Khi **demo hoặc đo với Gemini thật**, đặt tách biệt thành phiên riêng:
- `FITORA_LLM_PROVIDER=gemini`
- `FITORA_TOOLS_CATALOG_ENABLED=true`
- `GEMINI_API_KEY=<key-thực-của-bạn>`
- `FITORA_RATE_LIMIT_ENABLED=true`

---

## 5. Khởi chạy stack đầy đủ & kiểm tra sức khỏe

```bash
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml config --quiet
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml up -d --build --wait --wait-timeout 240
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml ps
```

Xác nhận nhanh các cổng bảo vệ và sức khỏe:

```bash
curl -fsS http://127.0.0.1:8082/nginx-health                  # 200 ok
curl -fsS http://127.0.0.1:8082/actuator/health/readiness     # 200 {"status":"UP"}
curl -i http://127.0.0.1:8082/actuator/prometheus              # 403 Forbidden (Nginx chặn)
curl -i http://127.0.0.1:8080/actuator/prometheus              # 401 Unauthorized (API port chặn)
```

Mở Grafana tại `http://127.0.0.1:3000` (qua SSH tunnel), đăng nhập bằng `GRAFANA_ADMIN_USER` / `GRAFANA_ADMIN_PASSWORD`, chọn dashboard **`FITORA Backend Overview`**.

---

## 6. Chạy bộ kịch bản tải `k6`

Các script nằm trong [`loadtest/k6/`](../loadtest/k6/):
- `chat-workload.js`: hỗ trợ 4 kịch bản (`smoke`, `baseline`, `ramp`, `overload`) và 3 chế độ (`sync`, `stream`, `mixed`).
- `run-k6.sh`: chạy trên Ubuntu VM qua Docker (`grafana/k6:0.57.0`).
- `run-k6.ps1`: chạy trên Windows qua Docker Desktop.

**Tách riêng 2 nhóm kết quả:** không bao giờ trộn số liệu `mock` (200 ms cố định) với số liệu `gemini` thật.

### 6.1. Smoke check (3 req/s trong 20s, mixed 70% JSON / 30% SSE)

```bash
SCENARIO=smoke MODE=mixed ./loadtest/k6/run-k6.sh
```

### 6.2. Baseline ổn định (5 req/s trong 10 phút, đúng đề xuất `REQUIREMENTS.md`)

```bash
SCENARIO=baseline MODE=mixed RATE_RPS=5 DURATION=10m DISTINCT_USERS=40 \
  SUMMARY_EXPORT=results/baseline-2inst.json ./loadtest/k6/run-k6.sh
```

### 6.3. Ramp tìm điểm nghẽn (5 → 15 → 30 → 50 req/s)

```bash
SCENARIO=ramp MODE=sync DISTINCT_USERS=80 \
  SUMMARY_EXPORT=results/ramp-2inst.json ./loadtest/k6/run-k6.sh
```

### 6.4. Overload & Recovery (30 VUs vượt trần `2 × 10 = 20`)

```bash
SCENARIO=overload MODE=sync OVERLOAD_VUS=30 DISTINCT_USERS=35 \
  SUMMARY_EXPORT=results/overload-2inst.json ./loadtest/k6/run-k6.sh
```

Kỳ vọng:
- `fitora_http_503_overloaded > 0` (từ chối có kiểm soát khi vượt `FITORA_RUN_CAPACITY`).
- `fitora_unexpected_error_rate == 0%` (không lỗi 500/connection reset/timeout ngoài dự kiến).
- Sau khi giảm về 4 VUs, `fitora_admission_occupied` hạ xuống và request mới trả `200` bình thường.

### 6.5. So sánh 1 instance vs 2 instance (công bằng)

Để kiểm chứng khả năng mở rộng ngang (`OBJ-05`/`OBJ-06`), chạy lại đúng kịch bản `baseline` và `ramp` khi chỉ bật `backend-a` (`http://127.0.0.1:8080`, `FITORA_RUN_CAPACITY=10`) và so sánh với cụm 2 backend qua Nginx (`http://127.0.0.1:8082`, tổng capacity `20`). Ghi nhận cả điểm nghẽn chung tại PostgreSQL/HikariCP.

---

## 7. Checklist ghi nhận vào báo cáo đồ án

Với mỗi lần đo, ghi rõ:
1. Git SHA (`git rev-parse --short HEAD`), ngày giờ, số lượng instance.
2. Cấu hình host: CPU, RAM, disk, JVM flags, PostgreSQL shared buffers / max connections.
3. Cấu hình app: `FITORA_LLM_PROVIDER`, `FITORA_MOCK_LLM_DELAY_MS`, `FITORA_RUN_CAPACITY`, `FITORA_DB_POOL_SIZE`, `FITORA_RATE_LIMIT_ENABLED`.
4. Kết quả k6: tổng request, `fitora_http_200`, `fitora_http_409_busy`, `fitora_http_503_overloaded`, `fitora_http_429_ratelimit`, `fitora_unexpected_error_rate`, `p50`/`p95`/`p99` riêng cho `sync` và `stream`.
5. Ảnh chụp Grafana `FITORA Backend Overview` cho 3 pha: **baseline → tăng tải → quá tải & phục hồi** (kèm `hikaricp_connections_pending`, `fitora_admission_occupied`, `fitora_admission_lingering`, `fitora_runs_stream_first_content_seconds`).

---

## 8. Dừng dịch vụ & dọn dẹp

```bash
# Dừng dịch vụ, giữ nguyên dữ liệu database & Prometheus
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml stop

# Xóa sạch cả volume (chỉ dùng cho môi trường thử nghiệm)
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml down -v --remove-orphans
```
