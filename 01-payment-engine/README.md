# SDD #1: Hệ Thống Xử Lý Thanh Toán Thời Gian Thực (Real-time Payment Processing Engine)

**Domain:** Fintech / Digital Payments
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Kotlin + Java 21

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn được giao xây dựng **Payment Processing Engine** — thành phần lõi của một nền tảng ví điện tử (Digital Wallet) phục vụ **15 triệu người dùng hoạt động hàng ngày**. Hệ thống phải xử lý:

- **Peer-to-peer transfers** (chuyển tiền giữa các ví)
- **Merchant payments** (thanh toán tại điểm bán)
- **Bill payments** (thanh toán hóa đơn)
- **Refund/Chargeback processing**

Đặc thù nghiệp vụ Fintech: **Mỗi đồng tiền phải chính xác tuyệt đối**. Không chấp nhận eventual consistency cho số dư tài khoản. Không chấp nhận double-spending. Không chấp nhận mất giao dịch.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Throughput** | ≥ 80,000 TPS (transactions per second) tại peak |
| **Latency (p50)** | < 15ms |
| **Latency (p99)** | < 50ms |
| **Availability** | 99.999% (Five-nines — downtime < 5.26 phút/năm) |
| **Data Durability** | Zero data loss — RPO = 0 |
| **Consistency** | Strong consistency cho balance updates |
| **Idempotency** | Mọi mutation operation phải idempotent |

> [!CAUTION]
> Với p99 < 50ms ở 80K TPS, bất kỳ GC pause nào > 30ms đều vi phạm SLA. Bạn **không được phép** dùng GC mặc định mà không tuning.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Kotlin 2.x (business logic) + Java 21 (performance-critical paths) |
| **Framework** | Spring Boot 3.3+ với Spring WebFlux HOẶC Ktor 3.x |
| **Concurrency** | Java Virtual Threads (JEP 444) cho I/O-bound, Kotlin Coroutines cho orchestration |
| **Message Broker** | Apache Kafka 3.7+ (exactly-once semantics bắt buộc) |
| **Primary DB** | PostgreSQL 16+ (ACID transactions cho balance) |
| **Cache** | Redis 7+ Cluster (distributed locking, idempotency keys) |
| **Inter-service Comm** | gRPC với Protobuf (service-to-service), REST (external APIs) |
| **Observability** | OpenTelemetry + Micrometer + Prometheus |
| **Containerization** | Docker + Kubernetes (Helm charts) |

---

## 4. Kiến Trúc Hệ Thống & Data Flow

### 4.1 Component Diagram

```
┌─────────────┐
│   Clients    │  (Mobile App, Web, POS Terminal)
└──────┬───────┘
       │ HTTPS/TLS 1.3
       ▼
┌─────────────────────────────────────────────────────────────┐
│                    API Gateway (Kong/Envoy)                  │
│  • Rate Limiting  • Authentication  • Request Routing       │
│  • TLS Termination  • Circuit Breaker                       │
└──────┬──────────────────────────────────┬───────────────────┘
       │ gRPC                             │ gRPC
       ▼                                  ▼
┌──────────────────┐            ┌──────────────────────┐
│  Payment Order   │            │  Account Service     │
│  Service         │◄──gRPC───►│                      │
│                  │            │  • Balance queries   │
│  • Validate tx   │            │  • Account status    │
│  • Idempotency   │            │  • KYC/AML checks    │
│  • Create order  │            └──────────┬───────────┘
└──────┬───────────┘                       │
       │ Kafka (payment.orders topic)      │ PostgreSQL
       ▼                                   ▼
┌──────────────────────────────────────────────────────┐
│              Payment Execution Engine                 │
│                                                      │
│  ┌────────────────┐    ┌─────────────────────────┐   │
│  │ Transaction    │    │  Saga Orchestrator       │   │
│  │ Processor      │    │                         │   │
│  │                │    │  • Debit source wallet   │   │
│  │ • Dedup check  │───►│  • Credit dest wallet    │   │
│  │ • Risk scoring │    │  • Update ledger         │   │
│  │ • Route to     │    │  • Compensate on failure │   │
│  │   processor    │    └─────────┬───────────────┘   │
│  └────────────────┘              │                    │
│                                  │                    │
└──────────────────────────────────┼────────────────────┘
                                   │
                    ┌──────────────┼──────────────┐
                    ▼              ▼              ▼
             ┌───────────┐ ┌───────────┐  ┌────────────┐
             │ Wallet DB │ │ Ledger DB │  │ Event Store│
             │ (PG)      │ │ (PG)      │  │ (Kafka)    │
             │           │ │           │  │            │
             │ Balances  │ │ Double-   │  │ Audit log  │
             │ + Locks   │ │ entry     │  │ + CDC      │
             └───────────┘ │ accounting│  └────────────┘
                           └───────────┘
                                   │
                                   ▼
                          ┌─────────────────┐
                          │ Notification    │
                          │ Service         │
                          │ (Push/SMS/Email)│
                          └─────────────────┘
```

### 4.2 Transaction Flow (Happy Path)

```
1. Client ──POST /v1/payments──► API Gateway
2. API Gateway ──gRPC──► Payment Order Service
3. Payment Order Service:
   a. Check idempotency key (Redis)
   b. Validate request schema
   c. Check account status (gRPC → Account Service)
   d. Create payment order (status=PENDING)
   e. Publish to Kafka topic [payment.orders]
   f. Return 202 Accepted + order_id to client

4. Payment Execution Engine consumes from [payment.orders]:
   a. Dedup check (Redis + DB)
   b. Real-time risk scoring
   c. Execute Saga:
      Step 1: DEBIT source wallet  (PostgreSQL advisory lock + UPDATE)
      Step 2: CREDIT dest wallet   (PostgreSQL advisory lock + UPDATE)
      Step 3: INSERT double-entry ledger records
      Step 4: UPDATE order status = COMPLETED
   d. Publish to Kafka topic [payment.events]

5. Notification Service consumes [payment.events]
   → Push notification to sender & receiver
```

### 4.3 Failure & Compensation Flow

```
Saga Compensation (bất kỳ step nào fail):
  Step 3 fail → Rollback Step 2 (reverse credit) → Rollback Step 1 (reverse debit)
  Step 2 fail → Rollback Step 1 (reverse debit)

Mỗi saga step phải:
  • Có compensating action
  • Idempotent (retry-safe)
  • Timeout-aware (max 5s per step, total saga timeout 15s)
```

---

## 5. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Double-Spending Prevention dưới High Concurrency

**Bài toán:** Khi 2 request chuyển tiền từ cùng 1 ví xảy ra đồng thời (cùng millisecond), làm sao đảm bảo không bao giờ xảy ra double-spending? Bạn có 80K TPS, nghĩa là hot wallets (ví merchant lớn) có thể nhận hàng nghìn concurrent writes/second.

**Yêu cầu:**
- Thiết kế locking strategy: so sánh **PostgreSQL Advisory Locks** vs **SELECT FOR UPDATE** vs **Optimistic Locking with version column** vs **Redis Distributed Lock (Redlock)**. Chọn và justify.
- Xử lý **lock contention** trên hot accounts: Khi 1 ví merchant nhận 5,000 payments/second, mọi request đều contend trên cùng 1 row. Giải pháp? (Gợi ý: nghĩ về **balance sharding** — chia balance thành N sub-balances).
- Đảm bảo **exactly-once processing** end-to-end: từ Kafka consumer → DB write. Phải handle consumer rebalance, duplicate delivery, và partial failure.

**Kiến thức cần chứng minh:** Distributed Locking, Database Isolation Levels, Kafka Exactly-Once Semantics (Transactional Producer/Consumer), Idempotency patterns.

---

### 🔴 Challenge 2: GC Tuning cho Ultra-Low Latency

**Bài toán:** Với p99 < 50ms, bạn có khoảng 20ms budget cho application logic (trừ network + serialization). Bất kỳ GC pause nào vượt quá ngưỡng đều gây SLA violation. JVM mặc định (G1GC) có thể gây pause 50-200ms ở heap size lớn.

**Yêu cầu:**
- So sánh và chọn GC algorithm: **ZGC** vs **Shenandoah** vs **G1GC (tuned)**. Justify với workload characteristics cụ thể (allocation rate, live set size, heap size).
- Cung cấp **JVM flags cụ thể** cho GC đã chọn, bao gồm: heap sizing, GC threads, concurrent phases tuning.
- Thiết kế **allocation-aware code**: Identify hot paths trong payment processing và giảm thiểu object allocation (object pooling, primitive types, value objects khi có Project Valhalla support).
- Implement **GC metrics monitoring**: Track GC pause time, allocation rate, promotion rate → alert khi tiệm cận SLA threshold.

**Kiến thức cần chứng minh:** JVM Internals (Memory Layout, TLAB, Card Table), GC Algorithms deep dive, JFR/JMC profiling, JVM tuning methodology.

---

### 🔴 Challenge 3: Kotlin Coroutines + Java Virtual Threads Interop trong Saga Orchestrator

**Bài toán:** Saga Orchestrator phải coordinate nhiều async steps (debit, credit, ledger write, notification). Bạn dùng Kotlin cho business logic nhưng một số library (JDBC driver, Redis client, gRPC stubs) là Java-native.

**Yêu cầu:**
- Thiết kế Saga Orchestrator sử dụng **Kotlin Coroutines** cho control flow, nhưng delegate I/O operations sang **Java Virtual Threads** khi cần tương tác với blocking Java libraries.
- Xử lý **Structured Concurrency**: Khi 1 saga step fail, tất cả concurrent operations trong cùng scope phải được cancel properly (không leak virtual threads).
- Giải quyết **Context Propagation**: OpenTelemetry trace context, MDC logging context, và transaction context phải được propagate chính xác khi chuyển đổi giữa Coroutine Dispatcher và Virtual Thread executor.
- Tránh **pinned virtual threads**: Identify các điểm mà virtual thread có thể bị pin vào carrier thread (synchronized blocks trong legacy libraries) và thiết kế workaround.

**Kiến thức cần chứng minh:** Kotlin Coroutines internals (ContinuationInterceptor, CoroutineContext), Virtual Threads (JEP 444, JEP 453 - Structured Concurrency preview), Thread pinning detection, Context propagation patterns.

---

## 6. Lộ Trình Thực Thi (Milestones)

### Milestone 1: Foundation & Single-Node Payment Processing (Tuần 1-3)

- [ ] Setup project structure (Gradle multi-module: `core`, `api`, `engine`, `common`)
- [ ] Implement domain models: `Wallet`, `Transaction`, `LedgerEntry` (Double-entry accounting)
- [ ] Implement single-node payment flow: validate → debit → credit → ledger write
- [ ] PostgreSQL schema design với proper indexing strategy
- [ ] Idempotency layer (Redis-backed idempotency key store)
- [ ] Unit tests + Integration tests (Testcontainers cho PG + Redis)
- [ ] **Deliverable:** Xử lý được 1,000 TPS trên single node, zero double-spending

### Milestone 2: Distributed Processing & Saga Pattern (Tuần 4-6)

- [ ] Kafka integration: Producer (transactional) + Consumer (exactly-once)
- [ ] Saga Orchestrator implementation (Kotlin Coroutines + Virtual Threads interop)
- [ ] Compensation logic cho mọi saga steps
- [ ] Distributed locking strategy cho hot accounts (balance sharding)
- [ ] gRPC service definitions + implementation
- [ ] Error handling: timeout, partial failure, network partition
- [ ] **Deliverable:** Multi-service payment flow hoạt động end-to-end với proper failure recovery

### Milestone 3: Performance Engineering & GC Tuning (Tuần 7-9)

- [ ] Load testing setup (Gatling hoặc k6)
- [ ] GC analysis: Run benchmarks với G1GC, ZGC, Shenandoah → chọn optimal
- [ ] JVM tuning: Heap sizing, GC flags, thread pool sizing
- [ ] Hot path optimization: Profiling với JFR, reduce allocations
- [ ] Lock contention analysis và optimization
- [ ] **Deliverable:** Đạt 80K TPS với p99 < 50ms trên 4-node cluster

### Milestone 4: Production Readiness (Tuần 10-12)

- [ ] OpenTelemetry distributed tracing (end-to-end trace cho mỗi payment)
- [ ] Prometheus metrics + Grafana dashboards (business + technical metrics)
- [ ] Circuit breaker + retry policies (Resilience4j)
- [ ] Chaos engineering: Simulate node failure, network partition, DB failover
- [ ] Kubernetes deployment manifests (Helm charts)
- [ ] Runbook documentation
- [ ] **Deliverable:** Production-grade system với observability, resilience, và deployment automation

---

> [!IMPORTANT]
> **Tiêu chí đánh giá cuối cùng:** Tôi sẽ chạy chaos test — kill random pods, inject network latency 500ms, simulate DB failover — trong khi maintain 80K TPS load. Hệ thống phải **tự phục hồi trong < 30 giây** mà không mất bất kỳ giao dịch nào.
