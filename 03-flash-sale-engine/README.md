# SDD #3: Hệ Thống Flash Sale & Quản Lý Tồn Kho Thời Gian Thực (Flash Sale Inventory Engine)

**Domain:** E-commerce / High-traffic Commerce
**Độ khó:** ★★★★☆
**Ngôn ngữ chính:** Kotlin + Java 21

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **Inventory & Flash Sale Engine** cho một sàn thương mại điện tử lớn (quy mô Shopee/Lazada). Thách thức cốt lõi: **Flash Sale** — sự kiện bán hàng giới hạn thời gian và số lượng, nơi **hàng triệu người dùng đồng loạt tranh mua vài nghìn sản phẩm trong vài giây đầu tiên**.

Yêu cầu nghiệp vụ:
- **Flash Sale Events:** 100 sản phẩm, mỗi sản phẩm chỉ có 500-5,000 units, bán hết trong 5-30 giây
- **Normal Commerce:** Catalog 50 triệu SKUs, xử lý đơn hàng thông thường song song với flash sale
- **Inventory Accuracy:** Không bao giờ oversell (bán quá số lượng tồn kho)
- **Fairness:** First-come-first-served, không cho phép bot/script abuse

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Peak RPS (Flash Sale start)** | ≥ 200,000 RPS (read: check availability) |
| **Peak TPS (Order creation)** | ≥ 50,000 TPS (write: place order) |
| **Latency — Inventory Check (p99)** | < 10ms |
| **Latency — Place Order (p99)** | < 100ms |
| **Availability** | 99.99% (during flash sale window) |
| **Oversell Rate** | 0% — STRICTLY ZERO |
| **Bot Detection Accuracy** | > 99% (block bots, no false positive > 0.1% cho legitimate users) |

> [!CAUTION]
> Flash sale tạo ra **traffic spike 100x** so với baseline trong vài giây. Hệ thống phải handle spike này mà KHÔNG cần scale-up (không đủ thời gian cho auto-scaling). Bạn phải **pre-provision** và thiết kế cho worst-case.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Kotlin 2.x (API + business logic) + Java 21 (hot path optimization) |
| **API Framework** | Ktor 3.x (non-blocking, lightweight) |
| **Inventory Cache** | Redis 7+ Cluster (primary inventory store during flash sale) |
| **Order Queue** | Apache Kafka 3.7+ (order processing pipeline) |
| **Primary DB** | PostgreSQL 16+ (source of truth cho inventory, orders) |
| **Distributed Lock** | Redis (Redlock) hoặc etcd |
| **Anti-Bot** | Custom solution: fingerprinting + rate limiting + CAPTCHA trigger |
| **CDN/Edge** | Request filtering tại edge (Lua scripts trên Nginx/OpenResty) |
| **Load Testing** | Gatling (Kotlin DSL) |

---

## 4. Kiến Trúc Hệ Thống & Data Flow

### 4.1 Component Diagram

```
┌──────────────┐
│   Clients    │ (Mobile App, Web Browser)
│  10M+ users  │
└──────┬───────┘
       │ HTTPS
       ▼
┌──────────────────────────────────────────────────────────┐
│                  CDN + Edge Layer                         │
│                                                          │
│  • Static asset serving                                  │
│  • Edge-side rate limiting (IP-based, 100 req/s/IP)      │
│  • Bot fingerprint scoring (TLS fingerprint, headers)    │
│  • Queue ticket system (virtual waiting room)            │
└──────────────┬───────────────────────────────────────────┘
               │ (filtered traffic, ~30% of original)
               ▼
┌──────────────────────────────────────────────────────────┐
│                    API Gateway (Envoy)                    │
│                                                          │
│  • JWT Authentication                                    │
│  • Per-user rate limiting (Redis)                        │
│  • Request deduplication (idempotency key)               │
│  • Flash sale traffic routing                            │
└──────┬───────────────────────────┬───────────────────────┘
       │ (normal traffic)          │ (flash sale traffic)
       ▼                           ▼
┌─────────────────┐    ┌──────────────────────────────────┐
│  Normal Order   │    │     Flash Sale Service            │
│  Service        │    │                                   │
│                 │    │  ┌─────────────────────────────┐  │
│  • Standard     │    │  │  Inventory Gate             │  │
│    checkout     │    │  │                             │  │
│  • Cart mgmt   │    │  │  • Atomic decrement          │  │
│  • Inventory    │    │  │    (Redis DECR)             │  │
│    reservation  │    │  │  • Return SUCCESS/SOLD_OUT  │  │
│                 │    │  │  • < 1ms per check          │  │
│                 │    │  └──────────┬──────────────────┘  │
│                 │    │             │ (only SUCCESS)       │
│                 │    │  ┌──────────▼──────────────────┐  │
│                 │    │  │  Order Creator              │  │
│                 │    │  │                             │  │
│                 │    │  │  • Create order record      │  │
│                 │    │  │  • Publish to Kafka         │  │
│                 │    │  │  • Return order_id          │  │
│                 │    │  └─────────────────────────────┘  │
└────────┬────────┘    └──────────────┬────────────────────┘
         │                            │
         │      Kafka: orders.flash   │
         │      Kafka: orders.normal  │
         ▼                            ▼
┌──────────────────────────────────────────────────────────┐
│              Order Processing Pipeline                    │
│                                                          │
│  • Payment processing (integrate with Payment Engine)    │
│  • Inventory DB sync (Redis → PostgreSQL)                │
│  • Order confirmation                                    │
│  • Inventory release on payment failure (timeout: 15min) │
└──────────────────────────┬───────────────────────────────┘
                           │
              ┌────────────┼────────────┐
              ▼            ▼            ▼
       ┌───────────┐ ┌──────────┐ ┌──────────────┐
       │ Order DB  │ │Inventory │ │ Notification │
       │ (PG)      │ │ DB (PG)  │ │ Service      │
       └───────────┘ └──────────┘ └──────────────┘
```

### 4.2 Flash Sale Lifecycle

```
Phase 1: PRE-SALE (T - 30 min)
  ├── Load inventory quantities into Redis (SET flash:item:{id}:qty 5000)
  ├── Warm up connection pools
  ├── Enable virtual waiting room (CDN edge)
  └── Pre-authenticate users (issue flash sale tokens)

Phase 2: SALE START (T = 0)
  ├── Open the gate → users released from waiting room in batches
  ├── Each purchase attempt:
  │   1. Redis DECR flash:item:{id}:qty
  │   2. If result >= 0 → SUCCESS → Create order → Kafka
  │   3. If result < 0 → SOLD OUT → INCR back → Return 410 Gone
  │   4. Order has 15-min payment window
  └── Real-time dashboard: remaining qty, orders/sec, queue depth

Phase 3: POST-SALE (T + 15 min)
  ├── Release unpaid inventory (Kafka delayed message / scheduler)
  ├── Sync final inventory state: Redis → PostgreSQL
  ├── Reconciliation job: Redis qty vs DB qty vs actual orders
  └── Generate sale report
```

---

## 5. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Atomic Inventory Decrement tại 50,000 TPS trên Redis Cluster

**Bài toán:** Sử dụng Redis DECR là hiển nhiên, nhưng trong Redis **Cluster** mode, nhiều keys có thể nằm trên các nodes khác nhau. Nếu 1 đơn hàng mua 3 items khác nhau (multi-item cart), bạn cần atomic decrement trên 3 keys — có thể nằm trên 3 Redis nodes khác nhau.

**Yêu cầu:**
- Thiết kế giải pháp cho **single-item flash sale**: Sử dụng Lua script trên Redis để đảm bảo atomic check-and-decrement. Handle race condition khi qty = 0.
- Mở rộng cho **multi-item checkout**: Khi items nằm trên các Redis slots khác nhau, Redis không hỗ trợ cross-slot transactions. Giải pháp? (Gợi ý: hash tag `{flash_sale_001}` để force cùng slot, hoặc 2-phase reservation pattern).
- Implement **inventory release**: Khi user không thanh toán trong 15 phút, inventory phải được trả lại. Sử dụng Redis keyspace notifications, delayed Kafka messages, hoặc scheduled job?
- **Consistency guarantee**: Sau khi flash sale kết thúc, Redis inventory count PHẢI khớp chính xác với tổng số orders trong PostgreSQL. Thiết kế reconciliation process.

**Kiến thức cần chứng minh:** Redis internals (single-threaded model, Lua atomicity guarantees, cluster slot mechanism), Distributed transactions patterns, Consistency models.

---

### 🔴 Challenge 2: Virtual Threads cho Massive Connection Handling

**Bài toán:** Tại T=0, hàng triệu connections đổ vào đồng thời. Traditional thread-per-request model với platform threads sẽ chết ở ~10,000 concurrent connections. Bạn cần handle **200,000+ concurrent connections** trên mỗi server instance.

**Yêu cầu:**
- Thiết kế API layer sử dụng **Java 21 Virtual Threads** thay vì Netty/Reactive model truyền thống. So sánh trade-offs:
  - Virtual Threads + blocking I/O (simple code, high concurrency)
  - Kotlin Coroutines + non-blocking I/O (Ktor's native model)
  - Reactive Streams (Project Reactor / WebFlux)
- Benchmark: Virtual Threads scalability — tại điểm nào Virtual Threads bắt đầu degrade? (Carrier thread exhaustion, memory per virtual thread, scheduler overhead).
- Xử lý **connection thundering herd**: 1 triệu users click "Buy" cùng lúc. Ngay cả với Virtual Threads, downstream services (Redis, Kafka) không thể handle 1M simultaneous requests. Thiết kế **request coalescing** hoặc **adaptive load shedding**.
- Monitor **Virtual Thread pinning**: Detect khi virtual threads bị pinned (synchronized blocks trong Redis client library / JDBC driver) và mitigate.

**Kiến thức cần chứng minh:** Virtual Threads scheduling model (ForkJoinPool carrier threads), Thread pinning detection (`-Djdk.tracePinnedThreads`), Load shedding patterns, Connection management.

---

### 🔴 Challenge 3: Anti-Bot & Fairness System

**Bài toán:** Flash sales attract bots. Nếu không có anti-bot system, 90% inventory sẽ bị bots mua hết trong < 1 giây, khiến real users không mua được → PR disaster.

**Yêu cầu:**
- Thiết kế **multi-layer bot detection** (implement ở JVM layer, không phải 3rd party service):
  - Layer 1: Request fingerprinting (TLS JA3 fingerprint, HTTP/2 settings, header order anomaly)
  - Layer 2: Behavioral analysis (request timing pattern — bots có latency cực thấp và pattern đều đặn)
  - Layer 3: Dynamic CAPTCHA trigger (chỉ trigger cho suspicious users, không ảnh hưởng legitimate users)
- Implement **Virtual Waiting Room** sử dụng Redis Sorted Set:
  - Users join queue → assigned position → released in batches (1,000 users/batch, every 2 seconds)
  - Position assignment phải fair (random, không theo connection speed)
  - Prevent queue jumping (signed, time-limited tokens)
- **Rate limiting architecture**: Implement distributed rate limiter sử dụng Redis, handle:
  - Per-user limit (10 requests/second)
  - Per-IP limit (100 requests/second)
  - Global limit (200,000 RPS — circuit breaker khi approach capacity)
  - Sliding window vs Token bucket — chọn và justify

**Kiến thức cần chứng minh:** Rate limiting algorithms (Token Bucket, Leaky Bucket, Sliding Window Log, Sliding Window Counter), Distributed rate limiting consistency, Bot detection heuristics.

---

## 6. Lộ Trình Thực Thi (Milestones)

### Milestone 1: Inventory Management Foundation (Tuần 1-2)

- [ ] Project structure: Ktor multi-module project
- [ ] Domain models: `Product`, `InventoryItem`, `FlashSaleEvent`, `Order`
- [ ] PostgreSQL schema: products, inventory, orders, flash_sale_events
- [ ] Redis integration: Inventory cache layer
- [ ] Basic CRUD APIs: Products, Inventory management
- [ ] **Deliverable:** Functional inventory management system với Redis caching

### Milestone 2: Flash Sale Core Engine (Tuần 3-5)

- [ ] Flash Sale lifecycle management (pre-sale → active → post-sale)
- [ ] Redis Lua scripts cho atomic inventory operations
- [ ] Order creation pipeline (Redis → Kafka → PostgreSQL)
- [ ] Inventory release mechanism (payment timeout)
- [ ] Reconciliation job (Redis ↔ PostgreSQL consistency check)
- [ ] Multi-item cart handling cho flash sale
- [ ] **Deliverable:** Flash sale engine passing correctness tests (zero oversell under concurrent load)

### Milestone 3: Scalability & Anti-Bot (Tuần 6-8)

- [ ] Virtual Threads integration + benchmark vs Coroutines
- [ ] Virtual Waiting Room implementation
- [ ] Multi-layer bot detection system
- [ ] Distributed rate limiting
- [ ] Load shedding và adaptive throttling
- [ ] Load test: 200K RPS read, 50K TPS write
- [ ] **Deliverable:** System handles flash sale traffic spike with bot protection

### Milestone 4: Production Polish (Tuần 9-10)

- [ ] Real-time flash sale dashboard (WebSocket push)
- [ ] Comprehensive monitoring: Inventory accuracy metrics, sale velocity, bot detection rates
- [ ] Chaos testing: Redis node failure during active sale, Kafka broker loss
- [ ] Performance profiling: JFR analysis, Virtual Thread pinning report
- [ ] Kubernetes deployment với pre-provisioned pod count cho flash sale
- [ ] **Deliverable:** Battle-tested flash sale system with full observability

---

> [!IMPORTANT]
> **Tiêu chí đánh giá:** Tôi sẽ chạy simulation: 5,000 units × 1 product, 100,000 concurrent users (mix 10% bots), all clicking "Buy" within 2 seconds. Yêu cầu: **Exactly 5,000 orders**, **0 oversell**, **0 legitimate users bị block nhầm**, **bots bị chặn > 95%**, **p99 < 100ms**.
