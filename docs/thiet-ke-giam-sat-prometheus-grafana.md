# Thiết kế giám sát và quan sát với Prometheus & Grafana

> **Trạng thái:** **Đã triển khai và kiểm chứng smoke test** (nhánh `feat/prometheus-grafana-token-tracking`) — đã tích hợp `micrometer-registry-prometheus`, cô lập `/actuator/prometheus` trên management port, export metric cho LLM token/chi phí ước tính USD, `CacheCounters`, Resilience4j circuit breaker, histogram percentiles, cùng overlay [compose.monitoring.yaml](../compose.monitoring.yaml) với Prometheus alerts và dashboard Grafana provisioning. Đã smoke test Docker Compose (Prometheus scrape `UP` cả `backend-a:8081` & `backend-b:8081`, 5/5 alert rule `ok`, Grafana nạp datasource + 15 panel) và xác minh `usageMetadata` trên Gemini API thật (`gemini-3.5-flash-lite`).
> Load test k6 trên VM và hiệu chỉnh ngưỡng cảnh báo sẽ thực hiện ở bước tiếp theo (`OBJ-05`, `OBJ-06`, `NFR-04`, `AC-05`).

---

## 1. Mục tiêu và ranh giới

- **Đáp ứng yêu cầu đồ án:** Đề tài *"Phát triển hệ thống bằng Spring Boot backend cho AI Agent quy mô lớn"* cần bằng chứng đo được về throughput, độ trễ (tách `first_event`, `first_content`, end-to-end), tỷ lệ lỗi, từ chối quá tải (`CONVERSATION_BUSY` vs `RUN_OVERLOADED`), tài nguyên JVM/DB pool và khả năng phục hồi khi tải giảm hoặc phụ thuộc gặp sự cố.
- **Giữ nguyên ranh giới kiến trúc ([ADR 0001](adr/0001-modular-monolith.md)):**
  - `fitora-core-ai` và `fitora-domain-fashion` **không** import Spring, Micrometer hay Prometheus SDK; chỉ giữ interface hook low-cardinality (`RunObserver`, `ToolObserver`).
  - `fitora-bootstrap` sở hữu dependency `micrometer-registry-prometheus`, cấu hình Actuator và ánh xạ metric.
  - `fitora-infrastructure` sở hữu metric adapter cho cache (`CacheCounters`) và Resilience4j circuit breaker của Gemini khi triển khai lát cắt này.
- **An toàn dữ liệu (`NFR-03`):** Tuyệt đối không gắn nhãn high-cardinality (`userId`, `conversationId`, `runId`) vào Prometheus labels; `runId` chỉ dùng trong log đã redact để truy vết sự cố.

---

## 2. Metric đã triển khai trong code

Khi bật `FITORA_ACTUATOR_EXPOSURE=health,prometheus` và tách `FITORA_MANAGEMENT_PORT=8081`, các metric dưới đây được xuất qua `GET :8081/actuator/prometheus` (mọi metric đều gắn common tags `application=fitora-backend`, `fitora_instance=<FITORA_INSTANCE_ID>` để không đụng label `instance` mặc định của Prometheus):

| Nhóm | Metric name | Loại | Labels | Nguồn code |
| --- | --- | --- | --- | --- |
| Run lifecycle | `fitora.runs.started` | Counter | — | [RunMonitoring.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/RunMonitoring.java) |
| Run lifecycle | `fitora.runs.active` | Gauge | — | `RunMonitoring.java` |
| Run lifecycle | `fitora.runs.finished` | Counter | `outcome` | `RunMonitoring.java` |
| Run lifecycle | `fitora.runs.duration` | Timer (+histogram) | `outcome` | `RunMonitoring.java` |
| Admission | `fitora.runs.rejected` | Counter | `reason` (`busy`, `overloaded`) | `RunMonitoring.java` |
| Admission | `fitora.admission.capacity` | Gauge | — | `RunMonitoring.java` |
| Admission | `fitora.admission.occupied` | Gauge | — | `RunMonitoring.java` |
| Admission | `fitora.admission.lingering` | Gauge | — | `RunMonitoring.java` |
| Rate limiting | `fitora.ratelimit.rejected` | Counter | `scope` (`chat`, `auth`) | [RateLimitInterceptor.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/security/RateLimitInterceptor.java) |
| Streaming (`FR-13`) | `fitora.runs.stream.first_event` | Timer (+histogram) | — | `RunMonitoring.java` |
| Streaming (`FR-13`) | `fitora.runs.stream.first_content` | Timer (+histogram) | — | `RunMonitoring.java` |
| Streaming (`FR-13`) | `fitora.runs.stream.disconnected` | Counter | — | `RunMonitoring.java` |
| Tool runtime | `fitora.tools.attempts` | Counter | `tool`, `outcome` | [ToolMonitoring.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/ToolMonitoring.java) |
| Tool runtime | `fitora.tools.execution.duration` | Timer (+histogram) | `tool`, `outcome` | `ToolMonitoring.java` |
| LLM usage & cost | `fitora.llm.calls` | Counter | `provider`, `model`, `operation` | [LlmUsageMonitoring.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/LlmUsageMonitoring.java) |
| LLM usage & cost | `fitora.llm.tokens` | Counter | `provider`, `model`, `operation`, `type` (`input`, `output`, `thought`, `cached_input`) | `LlmUsageMonitoring.java` |
| LLM usage & cost | `fitora.llm.estimated.cost.usd` | Counter | `provider`, `model`, `operation` | `LlmUsageMonitoring.java` |
| Cache | `fitora.cache.requests` | FunctionCounter | `cache` (`embedding`, `catalog`), `result` (`hit`, `miss`, `error`) | [InfrastructureMetricsConfiguration.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/InfrastructureMetricsConfiguration.java) |
| Cache | `fitora.cache.hit.rate` | Gauge | `cache` (`embedding`, `catalog`) | `InfrastructureMetricsConfiguration.java` |
| Circuit breaker | `resilience4j.circuitbreaker.state` | Gauge | `name`, `state` | `InfrastructureMetricsConfiguration.java` |
| Circuit breaker | `resilience4j.circuitbreaker.failure.rate` | Gauge | `name` | `InfrastructureMetricsConfiguration.java` |
| Circuit breaker | `resilience4j.circuitbreaker.buffered.calls` | Gauge | `name`, `kind` | `InfrastructureMetricsConfiguration.java` |
| Circuit breaker | `resilience4j.circuitbreaker.calls` | Counter | `name`, `kind` (`successful`, `failed`, `ignored`) | `InfrastructureMetricsConfiguration.java` |
| Circuit breaker | `resilience4j.circuitbreaker.not.permitted.calls` | Counter | `name` | `InfrastructureMetricsConfiguration.java` |

Ngoài ra, Spring Boot Actuator tự động xuất: `jvm_memory_*`, `jvm_gc_*`, `jvm_threads_*`, `process_cpu_usage`, `hikaricp_connections_*`, `http_server_requests_*`.

---

## 3. Chạy nhanh stack giám sát cục bộ

```powershell
# Cần thiết lập FITORA_DB_PASSWORD, FITORA_JWT_SECRET, GRAFANA_ADMIN_PASSWORD trong .env
docker compose -f compose.yaml -f compose.multi-instance.yaml -f compose.monitoring.yaml up -d --build
```

- Prometheus UI (loopback): `http://127.0.0.1:9090` (config: [prometheus.yml](../monitoring/prometheus/prometheus.yml), rules: [alerts.yml](../monitoring/prometheus/alerts.yml)).
- Grafana UI (loopback): `http://127.0.0.1:3000` (dashboard tự nạp: [fitora-overview.json](../monitoring/grafana/dashboards/fitora-overview.json)).
- `/actuator/prometheus` **chỉ** mở trên cổng management nội bộ (`8081` trong container) và trả `401`/`403` trên cổng API public (`8080`).
- **Phần còn mở:** `postgres_exporter` / `cAdvisor` (tùy chọn khi benchmark VM), load test k6 3 pha, chụp ảnh dashboard Grafana thực tế và hiệu chỉnh ngưỡng cảnh báo sau khi chạy tải (`OBJ-05`, `OBJ-06`).

---

## 4. Kiến trúc triển khai đề xuất (Docker Compose profile)

Tách thành overlay riêng `compose.monitoring.yaml` (hoặc `--profile monitoring`) để không làm nặng môi trường dev local khi chỉ chạy test:

```mermaid
flowchart LR
    LB["Load Generator (k6 / JMeter)"] --> A["backend-a:8080"]
    LB --> B["backend-b:8080"]
    P["Prometheus (internal network)"] -- "scrape :8081/actuator/prometheus (5s)" --> A
    P -- "scrape :8081/actuator/prometheus (5s)" --> B
    G["Grafana (127.0.0.1:3000)"] -- "PromQL" --> P
```

### Bảo mật endpoint metrics (`NFR-03`)
- Đặt `management.server.port` riêng (ví dụ `8081` trong container, không publish ra Internet; chỉ Prometheus trong mạng Docker nội bộ truy cập được).
- Chỉ expose `health,prometheus` trên management port; giữ nguyên deny-by-default cho toàn bộ API nghiệp vụ trên cổng `8080`.
- Trên môi trường VM, truy cập Grafana qua SSH tunnel (`127.0.0.1:3000`) và đặt mật khẩu admin qua `.env`, không commit credential vào Git.

### Thay đổi tối thiểu ở `fitora-bootstrap` (khi bắt tay code)
- Thêm dependency `io.micrometer:micrometer-registry-prometheus` (phiên bản do Spring Boot BOM quản lý) vào `fitora-bootstrap/pom.xml`.
- Bật cấu hình `management.endpoints.web.exposure.include` và histogram trong `application.yml` (hoặc profile riêng).
- Cập nhật `SecurityConfiguration` để permit `/actuator/prometheus` **chỉ** khi bị cô lập trên management port nội bộ (hoặc xác thực riêng nếu chung cổng).

---

## 5. Dashboard Grafana tối thiểu (4 nhóm panel)

| Nhóm panel | Câu hỏi PM/PO trả lời được | PromQL gợi ý |
| --- | --- | --- |
| **1. Lưu lượng & Kết quả Run** | Backend xử lý được bao nhiêu run/s? Lỗi và timeout chiếm bao nhiêu %? | `sum by (outcome) (rate(fitora_runs_finished_total[1m]))` |
| **2. Độ trễ & Trải nghiệm Streaming** | Khách đợi bao lâu để thấy `run_started`, `content` đầu tiên và kết thúc? | `histogram_quantile(0.95, sum by (le) (rate(fitora_runs_stream_first_content_seconds_bucket[1m])))` |
| **3. Admission & Điểm nghẽn tài nguyên** | Hệ thống có đang chạm trần capacity không? Có worker kẹt sau timeout không? Hikari pool có chờ? | `fitora_admission_occupied`, `fitora_admission_lingering`, `sum by (reason) (rate(fitora_runs_rejected_total[1m]))`, `hikaricp_connections_pending` |
| **4. Tool & Phụ thuộc AI** | Tool `search_catalog` có lỗi/chậm không? Gemini circuit breaker có mở không? Cache hit rate ra sao? | `sum by (tool, outcome) (rate(fitora_tools_attempts_total[1m]))`, `resilience4j_circuitbreaker_state` |

---

## 6. Ngưỡng cảnh báo khởi đầu (Alerting — cần hiệu chỉnh sau load test)

| Điều kiện | Mức độ | Hành động kiểm tra |
| --- | --- | --- |
| `fitora_admission_lingering > 0` kéo dài > 2 phút | Warning | Kiểm tra worker bị treo I/O/DB không phản hồi interrupt (đang chiếm slot capacity). |
| Tỷ lệ `RUN_OVERLOADED` > 5% trong 3 phút | Warning | Xác định do tăng tải thật, Gemini chậm kéo dài, hay `FITORA_RUN_CAPACITY` quá thấp. |
| `resilience4j_circuitbreaker_state{name="gemini",state="open"} == 1` | Critical | Gemini đang quá tải/lỗi (429/5xx/network); kiểm tra quota và fallback/trải nghiệm khách. |
| `hikaricp_connections_pending > 0` kéo dài > 30 giây | Warning | Có truy vấn DB chậm hoặc transaction giữ lâu hơn dự kiến. |
| `rate(fitora_runs_finished_total{outcome="FAILED"}[5m]) / rate(fitora_runs_finished_total[5m]) > 0.02` | Warning | Truy vết `run_finished` theo `runId` và `errorCode` trong log. |

---

## 7. Tiêu chí nghiệm thu khi triển khai lát cắt này

- `GET /actuator/prometheus` **không** truy cập được qua cổng API public (`8080`), chỉ trả dữ liệu qua mạng nội bộ / management port.
- Kiểm tra output scrape không chứa `userId`, `conversationId`, `runId`, token hay nội dung hội thoại.
- Chạy kịch bản load test bằng k6/JMeter (tách riêng **mock** vs **live Gemini**) và chụp ảnh dashboard Grafana cho 3 pha: baseline → tăng tải → quá tải & phục hồi (`OBJ-05`, `OBJ-06`, `AC-05`).
- Lưu rõ phiên bản Git SHA, cấu hình CPU/RAM, `FITORA_RUN_CAPACITY`, số lượng instance và kết quả thực tế vào báo cáo đồ án.
