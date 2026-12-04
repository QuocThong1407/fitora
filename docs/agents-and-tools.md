# Agent và capability (port) hiện có

Tác giả: Chuyễn. Reviewer: Thông. Ngày: 03/12/2026.
Nguồn: đọc code trên `develop` (AgentConfiguration, AgentOrchestrator, 3 agent, classifier).

## 1. Agent đã đăng ký (AgentConfiguration)

| Order | Bean | name() | Intent | Chủ sở hữu | Trạng thái |
|---|---|---|---|---|---|
| 1 | fashionStylistAgent | fashion-stylist | outfit_suggestion | Chuyễn | Thật |
| 2 | stubAgent | stub-agent | general | Chuyễn | Giả, trả câu cố định; không có đường tới (code chết) |
| 3 | fitAdvisorAgent | fit-advisor | size_advice | Chuyễn | Thật |
| 4 | visualSearchAgent | visual-search | visual_search | Chuyễn | Thật |

Ba agent thật, một stub. Intent trùng nhau làm ứng dụng lỗi khi khởi động (AgentOrchestrator).

## 2. Luồng định tuyến

1. ChatController -> ConversationService -> AgentOrchestrator.handle(AgentRequest).
2. Classifier chọn intent trong tập intent đã đăng ký:
   - Có ảnh đính kèm: `visual_search` (cả Gemini lẫn mock).
   - Gemini: `FashionIntentClassifier` hỏi LLM, trả `size_advice`, `outfit_suggestion` hoặc `unknown`. Yêu cầu vừa size vừa outfit thì chọn `size_advice`. Kết quả phụ thuộc model, chưa kiểm chứng live.
   - Mock: `MockFashionIntentClassifier` dùng từ khóa, chỉ để demo local.
3. Intent `unknown` hoặc không có agent: trả câu hỏi làm rõ (agent = router).
4. Classifier ném lỗi: trả metadata `error=classifier_failure`, ConversationService đánh dấu run FAILED (503).
5. Intent `general` hiện không classifier nào trả ra, nên StubAgent không có đường tới (đã kiểm chứng bằng tìm chuỗi "general" trong code: chỉ khai báo trong StubAgent).

## 3. Chi tiết từng agent

| Agent | Tham số cố định | Phụ thuộc (port) |
|---|---|---|
| fashion-stylist | TOP_K=8, tối đa 3 món/outfit, lịch sử 6 tin, prompt `/prompts/stylist-system.txt` | LlmClient, EmbeddingClient, ProductRetriever, StylistProfileProvider |
| fit-advisor | TOP_K=3, MIN_SCORE=0,70, MIN_GAP=0,03 | EmbeddingClient, ProductRetriever, SizeChartProvider, MeasurementProvider |
| visual-search | TOP_K=5, MIN_SCORE=0,35 | ProductRetriever (bean `visualProductRetriever`) |

Visual Search nhận embedding ảnh từ đính kèm, không gọi LLM.

## 4. Capability (port) dùng chung

| Port | Module định nghĩa | Cài đặt | Dùng bởi |
|---|---|---|---|
| ProductRetriever | fashion.catalog | JdbcProductRetriever (pgvector) | Stylist, Fit, Visual |
| ProductCatalogRepository | fashion.catalog | PostgresProductCatalogRepository | API Catalog (Chuyễn nhận lại từ Thông) |
| LlmClient | core | GeminiLlmClient / MockLlmClient | Stylist, classifier |
| EmbeddingClient | core | GeminiEmbeddingClient / MockEmbeddingClient | Stylist, Fit |
| SizeChartProvider, MeasurementProvider, MeasurementUpdater | fashion.fit | Jdbc* | Fit Advisor, API số đo |
| StylistProfileProvider | fashion.stylist | JdbcStylistProfileProvider | Stylist |
| ProfileUpdater | fashion.profile | JdbcProfileUpdater | PATCH /api/users/me/profile |

Lưu ý: `ProductCatalogRepository` (duyệt danh mục, không dùng vector) và `ProductRetriever` (tìm vector) là hai đường đọc cùng bảng `fashion.products`. Agent hiện chỉ dùng `ProductRetriever`.

## 5. Hợp đồng chung (Agent, AgentRequest, AgentResponse)

- `Agent`: `name()`, `supportedIntents()`, `handle(AgentRequest)`.
- `AgentRequest(userId, sessionId, message, context, attachments, deadline)`.
- `AgentResponse(text, type, data, metadata)`; map không null.
- Orchestrator luôn ghi `metadata.agent` = tên agent xử lý.
- Khóa `metadata.error` có mặt nghĩa là lượt FAILED.

## 6. Chưa có / còn mở

- Chưa có tool runtime (registry, phân quyền, giới hạn chạy theo tool). Hiện agent gọi trực tiếp các port ở mục 4, đây là "capability", chưa phải "tool". Docs/DECISIONS.md ghi "Tool runtime" còn mở.
- StubAgent là code chết: không classifier nào trả intent `general` (đã kiểm chứng). Đề xuất xóa trong PR code riêng.
- Chưa kiểm chứng định tuyến Gemini trên mixed request.
