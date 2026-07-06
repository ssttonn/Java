# SDD #6: Trạm Điều Phối & Cổng Giao Tiếp AI/LLM (AI/LLM Gateway & Orchestrator)

**Domain:** AI / Platform Engineering (LLMOps)
**Độ khó:** ★★★★☆
**Ngôn ngữ chính:** Kotlin (Coroutines cực kỳ phù hợp cho streaming) + Java 21

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Trong kỷ nguyên GenAI, mọi team trong công ty đều muốn tích hợp LLM (OpenAI, Anthropic, Gemini, hoặc local models như Llama 3) vào sản phẩm. Tuy nhiên, gọi trực tiếp API của LLM providers sinh ra vô số vấn đề: chi phí token mất kiểm soát, rate limit của provider bị chạm ngưỡng, lộ lọt dữ liệu nhạy cảm (PII), và vendor lock-in.

Bạn cần xây dựng một **AI/LLM Gateway tập trung** phục vụ toàn công ty. Các services nội bộ sẽ gọi Gateway này thay vì gọi trực tiếp OpenAI.

Gateway phải thực hiện:
- **Token-based Rate Limiting & Quota Management:** Giới hạn theo team, theo project, theo user.
- **Model Routing & Fallback:** Tự động switch sang model dự phòng (vd: GPT-4 bị lỗi -> switch sang Claude 3.5) mà không làm gián đoạn client.
- **Semantic Caching:** Cache kết quả dựa trên ý nghĩa ngữ nghĩa (semantic similarity) thay vì exact text match để tiết kiệm chi phí.
- **PII Redaction:** Tự động phát hiện và che giấu thông tin nhạy cảm (SSN, credit card) trước khi gửi prompt cho provider bên ngoài.
- **Streaming Support:** Hỗ trợ hoàn hảo Server-Sent Events (SSE) để truyền từng token về cho client theo thời gian thực.
- **Observability:** Track chính xác chi phí token, latency, error rate per model/team.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Throughput** | 10,000 requests/giây (RPS) |
| **Added Latency (Gateway overhead)** | < 15ms (không tính thời gian LLM generate) |
| **Streaming Overhead** | Token đầu tiên tới client bị trễ < 5ms so với khi nhận từ provider |
| **Semantic Cache Hit Rate** | > 30% cho các domain QA/Support |
| **Availability** | 99.99% |
| **PII Detection Latency** | < 20ms per prompt |

> [!CAUTION]
> Khác với API Gateway thông thường, LLM Gateway xử lý **streaming connections rất dài** (có thể kéo dài 10-30 giây). Một server có thể phải giữ hàng chục ngàn kết nối đang mở chờ tokens. Quản lý thread và connection pool là sống còn.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Kotlin (sử dụng Kotlin Flow / Coroutines cho SSE) |
| **Web Framework** | Spring WebFlux hoặc Ktor (non-blocking) |
| **Vector Database** | Milvus, Qdrant hoặc pgvector (cho Semantic Caching) |
| **Cache/Rate Limiting**| Redis (cho exact-match cache và token bucket) |
| **Message Broker** | Kafka (để log audit trails và token usage) |
| **Embedding Model** | Local lightweight model (vd: sentence-transformers) chạy qua ONNX Runtime trên JVM |
| **PII Detection** | Presidio (hoặc custom regex/local NLP models) |

---

## 4. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Semantic Caching Optimization dưới áp lực High Concurrency

**Bài toán:** Khi một request đến, bạn cần tạo embedding vector cho prompt, sau đó search (k-NN) trong Vector DB để xem có prompt nào tương tự (> 95% similarity) đã được trả lời chưa. Nếu có, trả về cache. Việc tính toán embedding và query Vector DB có thể rất chậm nếu không làm đúng.

**Yêu cầu:**
- Tích hợp **ONNX Runtime (Java API)** để chạy embedding model cục bộ ngay trên Gateway (không gọi API ngoài để lấy embedding, tránh network hop).
- Xử lý Thread Pooling: Việc tính embedding qua ONNX là CPU-bound (hoặc GPU-bound). Làm sao để Kotlin Coroutines không bị block thread khi gọi C++ native library của ONNX? Bạn phải sử dụng custom dispatcher (`Dispatchers.IO` hoặc dedicated thread pool).
- **Cache Invalidation:** Khi nội dung nền thay đổi, làm sao invalidate semantic cache? (Gợi ý: Time-to-Live (TTL) và tag-based invalidation).

### 🔴 Challenge 2: Streaming (SSE) Proxying & Token Counting Real-time

**Bài toán:** Gateway phải proxy response stream từ OpenAI/Anthropic về client. Đồng thời, Gateway PHẢI đếm được số token sinh ra để trừ quota của tenant.

**Yêu cầu:**
- Sử dụng **Kotlin Flow** để consume Server-Sent Events (SSE) từ upstream và produce SSE cho downstream client. Đảm bảo **zero-buffering** — nhận được token nào đẩy đi token đó lập tức.
- Xử lý **Backpressure**: Nếu client mạng chậm, không tiêu thụ kịp token, Gateway không được đệm vô hạn vào bộ nhớ (OOM). Phải implement TCP backpressure truyền ngược lên provider hoặc drop.
- Tính toán Token in-stream: Tích hợp thư viện tokenizer (như JTokkit) để đếm token *trong khi* luồng dữ liệu đang stream qua. Không được đợi stream kết thúc mới đếm vì nếu connection ngắt giữa chừng, bạn sẽ mất track lượng token đã tiêu thụ.

### 🔴 Challenge 3: Fallback & Retry Logic trong Streaming

**Bài toán:** Bạn gửi request tới GPT-4. Stream bắt đầu chảy được 10 token thì OpenAI API sập ngắt kết nối (502 Bad Gateway). Client đã nhận được 10 token đầu.

**Yêu cầu:**
- Thiết kế chiến lược xử lý lỗi giữa chừng trong streaming. Bạn có hai lựa chọn:
  1. Trả lỗi đứt gãy về client và yêu cầu client thử lại.
  2. Gateway tự động gọi model fallback (Claude 3.5), bỏ qua 10 tokens đầu Claude sinh ra và stream tiếp phần còn lại (Rất khó).
- Quản lý State: Circuit Breaker cho LLM Providers (Resilience4j). LLM API rate limit rất phức tạp (limit theo RPM - requests per min, và TPM - tokens per min). Thiết kế circuit breaker nhận biết headers `x-ratelimit-reset` để mở lại connection.

---

## 5. Lộ Trình Thực Thi

- **Milestone 1:** Xây dựng core proxy hỗ trợ REST và SSE streaming. Implement Tokenizer (JTokkit) để đếm token và rate limit dựa trên Redis.
- **Milestone 2:** Tích hợp Fallback Routing & Circuit Breaker. Hỗ trợ nhiều LLM providers với chung một interface (chuẩn hóa I/O theo định dạng OpenAI).
- **Milestone 3:** Triển khai Semantic Caching với ONNX Runtime (CPU) + pgvector/Qdrant. Đánh giá độ trễ của embedding generation.
- **Milestone 4:** Cài đặt PII Redaction pipeline (chạy trước khi gọi embedding và upstream). Async logging toàn bộ usage metrics ra Kafka.
