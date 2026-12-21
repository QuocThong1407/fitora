# Thiết kế giám sát và quan sát với Prometheus & Grafana

> **Trạng thái:** Đề xuất thiết kế cho lát cắt tiếp theo — **chưa triển khai** Prometheus/Grafana và chưa mở `/actuator/prometheus`.
> Tài liệu này đối chiếu chính xác các metric **đã có trong code** (Micrometer trong bộ nhớ) và các phần **cần bổ sung** để phục vụ đánh giá tải (`OBJ-05`, `OBJ-06`, `NFR-04`, `AC-05`).

---

## 1. Mục tiêu và ranh giới

- **Đáp ứng yêu cầu đồ án:** Đề tài *"Phát triển hệ thống bằng Spring Boot backend cho AI Agent quy mô lớn"* cần bằng chứng đo được về throughput, độ trễ (tách `first_event`, `first_content`, end-to-end), tỷ lệ lỗi, từ chối quá tải (`CONVERSATION_BUSY` vs `RUN_OVERLOADED`), tài nguyên JVM/DB pool và khả năng phục hồi khi tải giảm hoặc phụ thuộc gặp sự cố.
- **Giữ nguyên ranh giới kiến trúc ([ADR 0001](adr/0001-modular-monolith.md)):**
  - `fitora-core-ai` và `fitora-domain-fashion` **không** import Spring, Micrometer hay Prometheus SDK; chỉ giữ interface hook low-cardinality (`RunObserver`, `ToolObserver`).
  - `fitora-bootstrap` sở hữu dependency `micrometer-registry-prometheus`, cấu hình Actuator và ánh xạ metric.
  - `fitora-infrastructure` sở hữu metric adapter cho cache (`CacheCounters`) và Resilience4j circuit breaker của Gemini khi triển khai lát cắt này.
- **An toàn dữ liệu (`NFR-03`):** Tuyệt đối không gắn nhãn high-cardinality (`userId`, `conversationId`, `runId`) vào Prometheus labels; `runId` chỉ dùng trong log đã redact để truy vết sự cố.

---

## 2. Metric hiện có trong code (tính đến 21/12/2026)

Hiện tại Actuator mới expose duy nhất `/actuator/health` ([application.yml](../fitora-bootstrap/src/main/resources/application.yml)); các metric dưới đây đã được đăng ký vào `MeterRegistry` trong bộ nhớ JVM:

| Nhóm | Metric name | Loại | Labels | Nguồn code |
| --- | --- | --- | --- | --- |
| Run lifecycle | `fitora.runs.started` | Counter | — | [RunMonitoring.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/RunMonitoring.java) |
| Run lifecycle | `fitora.runs.active` | Gauge | — | `RunMonitoring.java` |
| Run lifecycle | `fitora.runs.finished` | Counter | `outcome` | `RunMonitoring.java` |
| Run lifecycle | `fitora.runs.duration` | Timer | `outcome` | `RunMonitoring.java` |
| Admission | `fitora.runs.rejected` | Counter | `reason` (`busy`, `overloaded`) | `RunMonitoring.java` |
| Admission | `fitora.admission.capacity` | Gauge | — | `RunMonitoring.java` |
| Admission | `fitora.admission.occupied` | Gauge | — | `RunMonitoring.java` |
| Admission | `fitora.admission.lingering` | Gauge | — | `RunMonitoring.java` |
| Streaming (`FR-13`) | `fitora.runs.stream.first_event` | Timer | — | `RunMonitoring.java` |
| Streaming (`FR-13`) | `fitora.runs.stream.first_content` | Timer | — | `RunMonitoring.java` |
| Streaming (`FR-13`) | `fitora.runs.stream.disconnected` | Counter | — | `RunMonitoring.java` |
| Tool runtime | `fitora.tools.attempts` | Counter | `tool`, `outcome` | [ToolMonitoring.java](../fitora-bootstrap/src/main/java/vn/fitora/bootstrap/observability/ToolMonitoring.java) |
| Tool runtime | `fitora.tools.execution.duration` | Timer | `tool`, `outcome` | `ToolMonitoring.java` |

Ngoài ra, khi bật `micrometer-registry-prometheus` trên Spring Boot Actuator, các metric hệ thống sẵn có sẽ tự động xuất hiện: `jvm_memory_*`, `jvm_gc_*`, `jvm_threads_*`, `process_cpu_usage`, `hikaricp_connections_*`, `http_server_requests_*`.

---

## 3. Khoảng trống cần bổ sung khi triển khai giám sát

1. **Circuit Breaker của Gemini (`GeminiHttp.java`):** Hiện mới ghi log khi đổi trạng thái; cần bind `CircuitBreaker` vào Micrometer (`TaggedCircuitBreakerMetrics`) để vẽ đồ thị `CLOSED` / `OPEN` / `HALF_OPEN` và số cuộc gọi bị từ chối khi breaker mở.
2. **Cache Embedding & Catalog (`CacheCounters.java`):** Hiện dùng `AtomicLong` và log định kỳ; cần đăng ký counter Micrometer theo nhãn cố định (`cache=embedding|catalog`, `result=hit|miss|error`) để theo dõi hit rate theo thời gian thực trên Grafana.
3. **Histogram percentiles (p50/p95/p99):** Bật `management.metrics.distribution.percentiles-histogram` cho `fitora.runs.duration`, `fitora.runs.stream.first_event`, `fitora.runs.stream.first_content` và `fitora.tools.execution.duration` để tính chính xác `histogram_quantile(...)` khi gộp nhiều instance (`backend-a`, `backend-b`).
4. **PostgreSQL & Container metrics (tùy chọn khi benchmark VM):** Cân nhắc thêm `postgres_exporter` / `cAdvisor` nếu cần đối chiếu CPU/RAM và lock/connection của database trong cùng dashboard khi load test (`OBJ-06`).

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
