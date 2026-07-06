# SDD #2: Nền Tảng Phân Tích Sự Kiện Thời Gian Thực (Distributed Real-time Event Analytics Platform)

**Domain:** Data Intensive Applications / Real-time Analytics
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Java 21 + Kotlin

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **Event Analytics Platform** cho một công ty SaaS B2B phục vụ **2,000 enterprise tenants**. Mỗi tenant gửi hàng triệu events/ngày (user clicks, API calls, system metrics, business events). Platform phải:

- **Ingest** events với throughput cực cao từ hàng nghìn nguồn đồng thời
- **Process** events theo thời gian thực: enrichment, aggregation, anomaly detection
- **Query** dữ liệu đã xử lý với latency thấp (ad-hoc analytics dashboards)
- **Multi-tenancy**: Hoàn toàn cô lập dữ liệu giữa các tenant, fair resource allocation

Đây là bài toán **write-heavy** cực đoan: tỷ lệ write:read = 100:1.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Ingestion Throughput** | ≥ 500,000 events/second (sustained), 2M events/second (burst) |
| **Event Size** | Avg 1KB, max 10KB |
| **End-to-end Latency** | Event ingested → queryable: < 5 seconds |
| **Query Latency (p99)** | < 200ms cho time-range aggregations (last 1h) |
| **Query Latency (p99)** | < 2s cho complex analytical queries (last 30 days) |
| **Data Retention** | Hot: 7 days, Warm: 90 days, Cold: 2 years |
| **Availability** | 99.99% (ingestion path), 99.9% (query path) |
| **Tenant Isolation** | Noisy neighbor protection — 1 tenant không thể ảnh hưởng performance tenant khác |

> [!WARNING]
> 500K events/second × 1KB = **500MB/s sustained write throughput**. Đây là ~43TB/ngày raw data. Bạn phải thiết kế storage tiering strategy nghiêm túc hoặc sẽ phá sản vì infrastructure cost.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 (data pipeline, performance-critical) + Kotlin (API layer, orchestration) |
| **Ingestion API** | Ktor 3.x hoặc Quarkus 3.x (reactive) + gRPC streaming |
| **Message Broker** | Apache Kafka 3.7+ (partitioned by tenant_id) |
| **Stream Processing** | Kafka Streams (embedded, stateful processing) HOẶC custom consumer groups |
| **Hot Storage** | Apache Cassandra 5.x (time-series optimized schema) HOẶC ScyllaDB |
| **Warm/Cold Storage** | Apache Parquet files trên Object Storage (MinIO/S3) |
| **Query Engine** | ClickHouse HOẶC Apache Druid (OLAP queries) |
| **Cache** | Redis 7+ (query result caching, rate limiting per tenant) |
| **Schema Registry** | Confluent Schema Registry (Avro/Protobuf) |
| **Observability** | OpenTelemetry + Prometheus + Grafana |

---

## 4. Kiến Trúc Hệ Thống & Data Flow

### 4.1 Component Diagram

```
┌──────────────────────────────────────────────────────────┐
│                    Event Producers                        │
│  (SDKs: JS, Python, Java, Go — batch & streaming mode)   │
└──────────────┬────────────────────┬──────────────────────┘
               │ HTTPS (batch)      │ gRPC Streaming
               ▼                    ▼
┌──────────────────────────────────────────────────────────┐
│              Ingestion Gateway Cluster                    │
│                                                          │
│  ┌─────────────┐  ┌─────────────┐  ┌─────────────┐     │
│  │ Gateway #1  │  │ Gateway #2  │  │ Gateway #N  │     │
│  │             │  │             │  │             │     │
│  │ • Auth      │  │ • Auth      │  │ • Auth      │     │
│  │ • Schema    │  │ • Schema    │  │ • Schema    │     │
│  │   validate  │  │   validate  │  │   validate  │     │
│  │ • Rate limit│  │ • Rate limit│  │ • Rate limit│     │
│  │ • Batch     │  │ • Batch     │  │ • Batch     │     │
│  │   compress  │  │   compress  │  │   compress  │     │
│  └──────┬──────┘  └──────┬──────┘  └──────┬──────┘     │
│         └────────────────┼────────────────┘              │
└──────────────────────────┼───────────────────────────────┘
                           │ Kafka Producer (batched, compressed)
                           ▼
┌──────────────────────────────────────────────────────────┐
│                    Apache Kafka Cluster                   │
│                                                          │
│  Topic: events.raw (partitioned by tenant_id, 256 parts) │
│  Topic: events.enriched                                  │
│  Topic: events.aggregated                                │
│  Topic: events.dead-letter                               │
│                                                          │
│  Retention: 72h │ Compaction: disabled │ Replication: 3  │
└──────────┬───────────────┬───────────────┬───────────────┘
           │               │               │
           ▼               ▼               ▼
┌────────────────┐ ┌───────────────┐ ┌──────────────────┐
│ Enrichment     │ │ Aggregation   │ │ Anomaly          │
│ Pipeline       │ │ Pipeline      │ │ Detection        │
│                │ │               │ │ Pipeline         │
│ • GeoIP lookup │ │ • Sliding     │ │                  │
│ • User agent   │ │   window aggs │ │ • Statistical    │
│   parsing      │ │ • Tumbling    │ │   anomaly detect │
│ • Event type   │ │   window aggs │ │ • Threshold      │
│   classification│ │ • Session     │ │   alerting       │
│ • Schema       │ │   windows     │ │ • ML model       │
│   evolution    │ │               │ │   inference      │
└───────┬────────┘ └───────┬───────┘ └────────┬─────────┘
        │                  │                   │
        ▼                  ▼                   ▼
┌──────────────────────────────────────────────────────────┐
│                   Storage Layer                           │
│                                                          │
│  ┌─────────────┐  ┌──────────────┐  ┌────────────────┐  │
│  │ Cassandra   │  │ ClickHouse   │  │ Object Storage │  │
│  │ (Hot: 7d)   │  │ (Warm: 90d)  │  │ (Cold: 2yr)   │  │
│  │             │  │              │  │ Parquet format │  │
│  │ Raw events  │  │ Pre-computed │  │ Compressed     │  │
│  │ Time-series │  │ aggregations │  │ Partitioned    │  │
│  └──────┬──────┘  └──────┬───────┘  └────────────────┘  │
│         └────────────────┘                               │
└──────────────────────────┼───────────────────────────────┘
                           │
                           ▼
┌──────────────────────────────────────────────────────────┐
│                    Query Service                          │
│                                                          │
│  • Query Router (hot vs warm vs cold)                    │
│  • Query Federation (merge results across stores)        │
│  • Result Caching (Redis)                                │
│  • Tenant-scoped query isolation                         │
│                                                          │
│  REST API ◄──── Analytics Dashboard (React)              │
└──────────────────────────────────────────────────────────┘
```

### 4.2 Ingestion Data Flow

```
1. SDK batches events (max 500 events or 5s window) → compress (LZ4) → POST /v1/events

2. Ingestion Gateway:
   a. Authenticate tenant (API key → tenant_id, JWT validation)
   b. Rate limit check (Redis: token bucket per tenant, global rate limit)
   c. Schema validation (Avro schema from Schema Registry)
   d. Assign event_id (ULIDv2 — time-sortable, globally unique)
   e. Enqueue to internal buffer (Disruptor ring buffer)
   f. Return 202 Accepted

3. Background Kafka Producer (batched):
   a. Accumulate events in buffer (max 64KB batch or 100ms)
   b. Compress batch (LZ4/Snappy)
   c. Produce to Kafka topic [events.raw] partition = hash(tenant_id) % 256
   d. Await acks=all (replication complete)
   e. Track per-tenant ingestion metrics

4. If Kafka produce fails:
   a. Retry with exponential backoff (max 3 retries)
   b. If still fails → write to local WAL (Write-Ahead Log) on disk
   c. Background recovery thread replays WAL when Kafka recovers
```

---

## 5. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Zero-Copy & Off-Heap Memory Management cho High-Throughput Ingestion

**Bài toán:** Ở 500K events/second, nếu mỗi event tạo ra Java objects thông thường (String, byte[], wrapper classes), bạn sẽ allocate **hàng GB/second** trên heap. Điều này khiến GC phải chạy liên tục, gây throughput collapse.

**Yêu cầu:**
- Thiết kế ingestion pipeline sử dụng **off-heap memory** (ByteBuffer.allocateDirect, Unsafe, hoặc thư viện Chronicle Bytes / Agrona) để minimize heap allocation.
- Implement **zero-copy pattern**: Dữ liệu từ network socket → Kafka producer mà KHÔNG deserialize thành Java objects trên đường đi (chỉ validate schema, extract partition key).
- So sánh và lựa chọn giữa **LMAX Disruptor** (ring buffer, mechanical sympathy) vs **Java Flow API (Reactive Streams)** vs **Virtual Threads + BlockingQueue** cho internal event pipeline.
- Tính toán và chứng minh bằng số liệu: Memory allocation rate trước và sau optimization, GC pause frequency và duration.

**Kiến thức cần chứng minh:** JVM Memory Model (Heap vs Off-Heap vs Direct Memory), ByteBuffer lifecycle (-XX:MaxDirectMemorySize), Mechanical Sympathy, Cache Line Padding, False Sharing prevention.

---

### 🔴 Challenge 2: Stateful Stream Processing với Exactly-Once Semantics

**Bài toán:** Aggregation Pipeline phải maintain **stateful computations** (sliding windows, session windows, counters) trên 500K events/second. State phải survive node crashes mà không mất dữ liệu, không duplicate counting.

**Yêu cầu:**
- Implement **Kafka Streams** stateful processing với:
  - Sliding window aggregation (ví dụ: count events per tenant per 5-minute window, sliding every 1 minute)
  - Session window detection (group events by user session, gap = 30 minutes)
  - Custom state stores nếu RocksDB default không đủ performance
- Xử lý **state store scaling**: Khi add/remove processing nodes, state phải được rebalance mà không gây data loss hoặc duplicate processing. Hiểu rõ **Kafka Streams partition assignment** và **standby replicas**.
- Xử lý **out-of-order events** và **late arrivals**: Events có thể arrive muộn tới 5 phút. Cần grace period, watermark strategy, và late event handling policy (recompute vs discard vs side-output).
- **Benchmark:** Đảm bảo single processing node handle ≥ 50K events/second với state store size < 10GB.

**Kiến thức cần chứng minh:** Kafka Streams internals (StreamThread, TaskManager, State Store), RocksDB tuning, Exactly-Once Semantics (EOS) implementation, Windowing semantics, Event-time vs Processing-time.

---

### 🔴 Challenge 3: Multi-Tenancy Resource Isolation (Noisy Neighbor Prevention)

**Bài toán:** Tenant A gửi 100K events/second (quota hợp lệ), nhưng điều này không được làm chậm ingestion của Tenant B (chỉ gửi 100 events/second). Resource isolation phải xảy ra ở MỌI layer: ingestion, processing, storage, query.

**Yêu cầu:**
- **Ingestion layer:** Implement **adaptive rate limiting** per tenant:
  - Token bucket per tenant (Redis-backed, distributed)
  - Dynamic quota adjustment dựa trên tenant tier (Free/Pro/Enterprise)
  - Back-pressure mechanism: Khi hệ thống overloaded, throttle proportionally (tenants sử dụng > fair share bị throttle trước)
- **Processing layer:** Thiết kế **weighted fair queuing** cho Kafka consumer threads:
  - Tenant A (Enterprise, high volume) nhận 60% processing capacity
  - Tenant B (Pro, medium volume) nhận 30%
  - Free tenants share 10%
  - Prevent head-of-line blocking
- **Query layer:** Implement **query cost estimation** và **concurrent query limiting** per tenant
- **Thread pool isolation:** Sử dụng **Bulkhead pattern** (separate thread pools per tenant tier) — nhưng 2,000 tenants × dedicated thread pool = thread explosion. Thiết kế giải pháp sử dụng Virtual Threads hoặc shared pool với fair scheduling.

**Kiến thức cần chứng minh:** Multi-tenancy patterns, Resource Governance, Fair Scheduling algorithms, Virtual Threads scalability, Bulkhead pattern optimization.

---

## 6. Lộ Trình Thực Thi (Milestones)

### Milestone 1: High-Performance Ingestion Pipeline (Tuần 1-3)

- [ ] Project setup: Gradle multi-module (`ingestion`, `processing`, `query`, `storage`, `common`)
- [ ] Ingestion Gateway: HTTP batch endpoint + gRPC streaming endpoint
- [ ] Schema validation layer (Avro + Schema Registry integration)
- [ ] Internal event pipeline: LMAX Disruptor hoặc alternative
- [ ] Kafka Producer: Batched, compressed, partitioned by tenant_id
- [ ] WAL (Write-Ahead Log) cho failure recovery
- [ ] Load test: Đạt 500K events/second ingestion trên 4-node gateway cluster
- [ ] **Deliverable:** Ingestion pipeline đạt target throughput, zero data loss

### Milestone 2: Stream Processing & Storage (Tuần 4-7)

- [ ] Kafka Streams topology: enrichment → aggregation → storage writer
- [ ] Stateful processing: sliding windows, session windows
- [ ] Cassandra schema design (time-series optimized, partition sizing)
- [ ] ClickHouse integration: Materialized views cho pre-computed aggregations
- [ ] Exactly-once semantics verification (chaos testing: kill consumers mid-processing)
- [ ] Storage tiering: hot → warm migration job
- [ ] **Deliverable:** End-to-end pipeline: ingest → process → store → queryable trong < 5s

### Milestone 3: Multi-Tenancy & Query Engine (Tuần 8-10)

- [ ] Per-tenant rate limiting (Redis token bucket, adaptive)
- [ ] Tenant resource isolation (weighted fair queuing)
- [ ] Query Service: Router (hot/warm/cold), federation, caching
- [ ] Query API: REST endpoints cho dashboards
- [ ] Tenant-scoped query isolation và cost limiting
- [ ] **Deliverable:** Multi-tenant system với noisy neighbor protection verified

### Milestone 4: Production Hardening (Tuần 11-13)

- [ ] Off-heap memory optimization cho ingestion hot path
- [ ] GC tuning cho each service profile (ingestion vs processing vs query)
- [ ] Comprehensive observability: per-tenant metrics dashboards
- [ ] Chaos engineering: Node failures, Kafka partition rebalance, Cassandra node loss
- [ ] Performance regression test suite (automated)
- [ ] Kubernetes deployment + HPA (Horizontal Pod Autoscaler) policies
- [ ] **Deliverable:** Production-grade analytics platform passing all chaos scenarios

---

> [!IMPORTANT]
> **Tiêu chí đánh giá:** Tôi sẽ gửi **2M events/second burst** trong 60 giây từ 1 single tenant, đồng thời monitor latency của 100 tenant khác. Nếu p99 latency của các tenant khác tăng > 20% so với baseline, bạn **fail** multi-tenancy isolation.
