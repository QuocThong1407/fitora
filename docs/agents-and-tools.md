# Agent và capability (port) hiện có

Tác giả: Chuyễn. Reviewer: Thông. Ngày: 03/12/2026.
Nguồn: đọc code trên `develop` (AgentConfiguration, AgentOrchestrator, 3 agent, classifier).

## 1. Agent đã đăng ký (AgentConfiguration)

| Order | Bean | name() | Intent | Chủ sở hữu | Trạng thái |
|---|---|---|---|---|---|
| 1 | fashionStylistAgent | fashion-stylist | outfit_suggestion | Chuyễn | Thật, khi `fitora.tools.catalog.enabled=false` (mặc định) |
| 1 | catalogStylistAgent | fashion-stylist | outfit_suggestion | Thông | Thật, khi `fitora.tools.catalog.enabled=true` (thay cho dòng trên) |
| 3 | fitAdvisorAgent | fit-advisor | size_advice | Chuyễn | Thật |
| 4 | visualSearchAgent | visual-search | visual_search | Chuyễn | Thật |

Luôn có ba agent (Stylist, Fit Advisor, Visual Search). Stylist có hai bản, mỗi lúc chỉ một bản được đăng ký theo cờ catalog tool. Số `Order` bỏ trống ở 2 vì đã xóa StubAgent. Intent trùng nhau làm ứng dụng lỗi khi khởi động (AgentOrchestrator).

## 2. Luồng định tuyến

1. ChatController -> ConversationService -> AgentOrchestrator.handle(AgentRequest).
2. Classifier chọn intent trong tập intent đã đăng ký:
   - Có ảnh đính kèm: `visual_search` (cả Gemini lẫn mock).
   - Gemini: `FashionIntentClassifier` hỏi LLM, trả `size_advice`, `outfit_suggestion` hoặc `unknown`. Yêu cầu vừa size vừa outfit thì chọn `size_advice`. Kết quả phụ thuộc model, chưa kiểm chứng live.
   - Mock: `MockFashionIntentClassifier` dùng từ khóa, chỉ để demo local.
3. Intent `unknown` hoặc không có agent: trả câu hỏi làm rõ (agent = router).
4. Classifier ném lỗi: trả metadata `error=classifier_failure`, ConversationService đánh dấu run FAILED (503).
5. Không agent nào hỗ trợ intent `general`. StubAgent (từng giữ intent này) đã bị xóa vì không classifier nào trả `general`.

## 3. Chi tiết từng agent

| Agent | Tham số cố định | Phụ thuộc (port) |
|---|---|---|
| fashion-stylist | TOP_K=8, tối đa 3 món/outfit, lịch sử 6 tin, prompt `/prompts/stylist-system.txt` | LlmClient, EmbeddingClient, ProductRetriever, StylistProfileProvider |
| fashion-stylist (bản catalog tool) | Tra `search_catalog` tối đa 20 sản phẩm, Gemini chọn 1 mã trong kết quả, hỏi loại sản phẩm nếu chưa rõ | ToolRuntime, ToolCallingModel (xem mục 6) |
| fit-advisor | TOP_K=3, MIN_SCORE=0,70, MIN_GAP=0,03 | EmbeddingClient, ProductRetriever, SizeChartProvider, MeasurementProvider |
| visual-search | TOP_K=5, MIN_SCORE=0,35 | ProductRetriever (bean `visualProductRetriever`) |

Visual Search nhận embedding ảnh từ đính kèm, không gọi LLM.

## 4. Capability (port) dùng chung

| Port | Module định nghĩa | Cài đặt | Dùng bởi |
|---|---|---|---|
| ProductRetriever | fashion.catalog | JdbcProductRetriever (pgvector) | Stylist, Fit, Visual |
| ProductCatalogRepository | fashion.catalog | PostgresProductCatalogRepository, bọc bởi CachingProductCatalogRepository | API Catalog, catalog tool (Chuyễn nhận lại từ Thông) |
| LlmClient | core | GeminiLlmClient / MockLlmClient | Stylist, classifier |
| EmbeddingClient | core.provider | GeminiEmbeddingClient / MockEmbeddingClient, bọc bởi CachingEmbeddingClient | Stylist, Fit |
| SizeChartProvider, MeasurementProvider, MeasurementUpdater | fashion.fit | Jdbc* | Fit Advisor, API số đo |
| StylistProfileProvider | fashion.stylist | JdbcStylistProfileProvider | Stylist |
| ProfileUpdater | fashion.profile | JdbcProfileUpdater | PATCH /api/users/me/profile |

`ProductCatalogRepository` và `ProductRetriever` đọc cùng bảng `fashion.products`. Luồng Stylist mặc định dùng `ProductRetriever` để tìm vector. Catalog tool gọi `CatalogSearch` qua `ProductCatalogRepository`.

## 5. Hợp đồng chung (Agent, AgentRequest, AgentResponse)

- `Agent`: `name()`, `supportedIntents()`, `handle(AgentRequest)`.
- `AgentRequest(userId, sessionId, message, context, attachments, deadline)`.
- `AgentResponse(text, type, data, metadata)`; map không null.
- Orchestrator luôn ghi `metadata.agent` = tên agent xử lý.
- Khóa `metadata.error` có mặt nghĩa là lượt FAILED.

## 6. Tool runtime cho Stylist

Bootstrap đăng ký tool `search_catalog` và cấp quyền cho `fashion-stylist`. Sau khi xác thực và chấp nhận run, Fashion xác định một loại sản phẩm từ yêu cầu hiện tại hoặc từ lượt người dùng đang tinh chỉnh. Fashion nhận diện các tên loại phổ biến trong catalog và mã được nêu rõ như “mã loại shirt”. Nếu chưa rõ loại, Stylist hỏi một câu về loại sản phẩm. Thiếu ngân sách vẫn có thể tra cứu. Core tra registry và kiểm tra quyền trước khi giải mã tham số và thực thi.

- Tool chỉ đọc trang đầu, tối đa 20 sản phẩm. Hai bộ lọc tùy chọn là `type` (mã loại như `shirt`) và `maxPrice` (số nguyên VND không âm, bao gồm đúng mức ngân sách). Bỏ qua trường nào để không lọc theo trường đó. Tool từ chối trường lạ hoặc giá trị sai kiểu.
- Kết quả chat đưa dữ liệu tra cứu vào `data.products` với `code`, `name`, `type`, `priceVnd` và `inStock`. Hàng còn tồn đứng trước hàng hết tồn. Danh sách rỗng là một lượt tra cứu thành công. Tool thiếu quyền, tham số sai, kết quả sai hoặc tra cứu lỗi làm run `FAILED` và API dùng lỗi `503 RUN_FAILED` hiện tại.
- Runtime dùng deadline của run trước và sau mỗi bước, đồng thời giữ cơ chế hủy worker của luồng chat. Thao tác PostgreSQL hoặc cache vẫn chịu các giới hạn riêng của adapter.

Để bật luồng Gemini, đặt `FITORA_LLM_PROVIDER=gemini`, `FITORA_TOOLS_CATALOG_ENABLED=true` và cấu hình `GEMINI_API_KEY` trên máy chạy ứng dụng. Giá trị mặc định của cờ là `false`, khi đó Stylist tiếp tục dùng luồng vector. Docker Compose hai backend truyền cờ này vào cả hai tiến trình.

Khi đã rõ loại, adapter gửi schema của tool trong request `generateContent` ở chế độ `AUTO`. Gemini nhận loại đã xác định và ngữ cảnh ngân sách. Nếu model bỏ đề xuất, đổi loại hoặc trả đề xuất sai định dạng, run báo lỗi theo cơ chế hiện tại. Luồng hỏi loại kết thúc trước bước gọi model chọn tool.

Sau khi tra cứu và validate kết quả, Core gọi lượt trả lời cuối với cùng deadline. Adapter gửi lại lượt đề xuất gốc, gồm chữ ký suy luận nếu Gemini trả về, rồi gửi các dòng catalog qua `functionResponse`. Lượt cuối đặt chế độ `NONE`; phản hồi chứa một yêu cầu gọi tool mới làm run `FAILED`. Hai lượt model dùng chung circuit breaker và mỗi lượt áp dụng chính sách retry hiện có. Retry lượt cuối chỉ gửi lại kết quả đã có.

Gemini chọn một mã sản phẩm trong kết quả. Fashion đối chiếu mã với catalog và dựng gợi ý từ tên, giá, tồn kho đã validate. Nếu mã rỗng, lạ hoặc model trả thêm nội dung, Stylist dùng câu trả lời catalog mặc định. Kết quả rỗng vẫn dùng thông báo không tìm thấy. [Tài liệu Gemini GenerateContent](https://ai.google.dev/api/generate-content)

`GeminiToolCallingModelTest` dùng Gemini giả lập qua HTTP để kiểm tra payload hai lượt, retry lượt cuối và từ chối gọi tool lần nữa. `CatalogToolChatIT` kiểm tra câu trả lời và run đã lưu qua API chat với PostgreSQL. Bộ ca tiếng Việt ngày 17/12/2026 xác nhận Gemini thật chọn được sản phẩm từ kết quả tra cứu. Streaming vẫn là bước triển khai sau. [Cách chạy bộ ca](kiem-thu-gemini-catalog.md)

## 7. Cache (Hazelcast)

- Mỗi backend chạy một node Hazelcast nhúng trong JVM (bật mặc định, tắt bằng `fitora.cache.enabled=false`).
- Cache embedding: `CachingEmbeddingClient` bọc `EmbeddingClient`. Khóa `provider:model:sha256(văn bản)`, TTL 24 giờ, tối đa 5000 mục mỗi node (LRU). Đây là cache nằm trên đường Stylist (luồng vector) và Fit Advisor.
- Cache catalog: `CachingProductCatalogRepository` bọc `ProductCatalogRepository`, chỉ phục vụ `GET /api/catalog/products`. Khóa `type|maxPrice|offset|limit`, TTL 60 giây. Không dùng cho `ProductRetriever` (tìm vector).
- Lỗi Hazelcast thì gọi thẳng nguồn. Lỗi từ nguồn không được cache.
- Cluster: đặt `FITORA_CACHE_MEMBERS` (ví dụ `backend-a:5701,backend-b:5701`) để các node join TCP-IP, cổng `fitora.cache.port` (mặc định 5701). Không đặt thì mỗi node đứng riêng. `compose.multi-instance.yaml` đã đặt biến này.
- Số liệu đo: xem [kết quả load test](ket-qua-load-test.md).

## 8. Chưa có / còn mở

- Streaming chưa triển khai (xem mục 6).
- Chưa đo hit rate của cache catalog, và chưa đo hit rate embedding với Gemini thật hay người dùng thật.
- Chưa đo p95 với Gemini thật hoặc nhiều session đồng thời.
