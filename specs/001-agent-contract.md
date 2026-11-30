<!-- specs/001-agent-contract.md -->
# 001 - Agent Contract

- Tác giả: Chuyễn
- Reviewer: Thông
- Trạng thái: Implemented (core, mock, stub, /api/chat)

## 1. Mục tiêu

Chốt hợp đồng giữa các module để các agent thật (Fashion Stylist, Visual Search, Size Advisor) thay thế được StubAgent mà không đổi API.

## 2. Interface (fitora-core-ai, chỉ dùng kiểu JDK)

| Kiểu | Định nghĩa |
|---|---|
| Agent | `String name()`, `Set<String> supportedIntents()`, `AgentResponse handle(AgentRequest)` |
| AgentRequest | `(UUID userId, UUID sessionId, String message, ConversationContext context, List<float[]> attachments)`; `context` null thì tạo rỗng, `attachments` null thì rỗng |
| AgentResponse | `(String text, AgentResponseType type, Map<String,Object> data, Map<String,Object> metadata)` |
| AgentResponseType | `TEXT`, `PRODUCT_LIST`, `SIZE_ADVICE` |
| ConversationContext | `(UUID sessionId, UUID userId, List<Message> messages)` |
| Message | `(role, content, Instant)`; role: `USER`, `ASSISTANT`, `SYSTEM` |
| LlmClient | `String chat(List<Message> messages)` |
| EmbeddingClient | `float[] embed(String text)`, 768 chiều |
| AgentOrchestrator | POJO, nhận `List<Agent>` qua constructor (null/rỗng ném `IllegalArgumentException`), đăng ký theo `supportedIntents()`; `handle(null)` ném `NullPointerException` |

Routing hiện tại: tạm route cứng về agent đầu tiên. Intent router làm sau.

## 3. Cấu hình provider

`fitora.llm.provider` = `mock` (mặc định) | `gemini` (chưa làm). Mock: vector 768 chiều tất định theo hash của text.

## 4. API

`POST /api/chat`, header `X-User-Id: <uuid>` (tạm, JWT làm sau). Không nhận userId từ body.

Request:

```json
{ "sessionId": "5f0c1e0e-6f0b-4c0e-9d8a-1f2b3c4d5e6f", "message": "Gợi ý outfit đi làm" }
```

`sessionId` tùy chọn; thiếu thì server tạo UUID. `message`: bắt buộc, không rỗng, tối đa 4000 ký tự.

Response 200:

```json
{
  "sessionId": "5f0c1e0e-6f0b-4c0e-9d8a-1f2b3c4d5e6f",
  "agent": "stub-agent",
  "reply": "<câu trả lời>",
  "data": {}
}
```

`agent` lấy từ `metadata.agent` của AgentResponse.

| Tình huống | Status | Ghi chú |
|---|---|---|
| Thiếu/sai `X-User-Id` | 401 | |
| Message rỗng hoặc > 4000 ký tự | 400 | `code: VALIDATION_ERROR` |
| Body JSON hỏng | 400 | `code: MALFORMED_REQUEST` |
| Endpoint chưa có rule (đã đăng nhập) | 403 | deny-by-default |

## 5. Schema (Flyway V1, V2)

Khóa chính UUID, cột snake_case, extension `vector`.

| Bảng | Nội dung |
|---|---|
| users | tài khoản người dùng |
| user_profiles | chiều cao, cân nặng, ngực, eo, hông; style_preference |
| products | id, name, category, description, style_tags, price, size_chart (JSONB) |
| product_embeddings | product_id, embedding `vector(768)`; index HNSW cosine |
| conversations | phiên hội thoại |
| messages | tin nhắn thuộc conversation |

Tên cột chi tiết: xem `fitora-infrastructure/src/main/resources/db/migration/` (`V1__*.sql`, `V2__core_schema.sql`).

## 6. Ngoài phạm vi

Intent router, Gemini client, JWT, Resilience4j, Fashion Stylist Agent thật.