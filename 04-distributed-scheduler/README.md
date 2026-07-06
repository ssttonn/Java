# SDD #4: Distributed Task Scheduler (Hệ Thống Lập Lịch Phân Tán)

**Domain:** Infrastructure / Platform Engineering
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Java 21 (primary) + Kotlin (API layer)

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **Distributed Task Scheduler** — một platform service nội bộ mà mọi team trong công ty (200+ microservices) sử dụng để schedule và execute các tác vụ nền. Đây là **critical infrastructure** — nếu scheduler chết, toàn bộ hệ thống bị ảnh hưởng.

Use cases cụ thể:
- **Cron jobs:** Chạy report hàng ngày, cleanup data, sync external systems (hàng triệu jobs)
- **Delayed tasks:** Gửi email reminder sau 24h, cancel unpaid orders sau 30 phút
- **Recurring workflows:** ETL pipelines chạy mỗi 5 phút, health checks mỗi 30 giây
- **One-time scheduled tasks:** Deploy scheduled (deploy lúc 2 AM), marketing campaign activation

Đặc thù: Scheduler phải **đảm bảo at-least-once execution** — task không bao giờ bị "quên". Nhưng cũng phải hỗ trợ **at-most-once** cho tasks không idempotent (qua configuration).

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Total Managed Tasks** | ≥ 10 triệu active scheduled tasks |
| **Task Throughput** | ≥ 100,000 task executions/second (dispatch rate) |
| **Scheduling Accuracy** | Task fire within ±500ms của scheduled time |
| **Availability** | 99.999% — scheduler DOWN = toàn bộ company DOWN |
| **Leader Election** | Failover trong < 3 giây khi leader node crash |
| **Duplicate Execution Rate** | < 0.001% (cho at-most-once tasks) |
| **Task Persistence** | Zero task loss — RPO = 0 |

> [!CAUTION]
> 10 triệu active tasks × kiểm tra "đã đến lúc chạy chưa?" mỗi giây = **10 triệu comparisons/second**. Naive implementation (poll all tasks) sẽ chết. Bạn phải thiết kế data structure cho O(1) hoặc O(log n) task retrieval.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 (scheduler core — performance critical) + Kotlin (REST API, dashboard) |
| **Scheduler Core** | Custom-built (KHÔNG sử dụng Quartz, Temporal, hay framework có sẵn) |
| **Consensus** | etcd hoặc ZooKeeper (leader election, cluster coordination) |
| **Task Storage** | PostgreSQL 16+ (task definitions, execution history) |
| **Time-indexed Queue** | Redis 7+ Sorted Sets (next-fire-time index) HOẶC custom Timing Wheel |
| **Task Dispatch** | Apache Kafka 3.7+ (reliable task delivery to executors) |
| **API Framework** | Ktor 3.x (task management REST API) |
| **Observability** | OpenTelemetry + Prometheus |

---

## 4. Kiến Trúc Hệ Thống & Data Flow

### 4.1 Component Diagram

```
┌──────────────────────────────────────────────────────────┐
│                  Task Producers (Clients)                 │
│                                                          │
│  200+ Microservices → REST API / SDK                     │
│  "Schedule task X to run at time T"                      │
│  "Schedule cron job Y every 5 minutes"                   │
└──────────────────────────┬───────────────────────────────┘
                           │ REST / gRPC
                           ▼
┌──────────────────────────────────────────────────────────┐
│                    Task API Service                       │
│                    (Ktor, stateless)                      │
│                                                          │
│  • Create/Update/Delete/Pause/Resume tasks               │
│  • Query task status, execution history                  │
│  • Validate cron expressions                             │
│  • Persist to PostgreSQL                                 │
│  • Index in Time Queue                                   │
└──────────────────────────┬───────────────────────────────┘
                           │
              ┌────────────┼────────────────┐
              ▼            ▼                ▼
       ┌───────────┐ ┌───────────┐  ┌──────────────────┐
       │ Task DB   │ │ Time      │  │ etcd Cluster     │
       │ (PG)      │ │ Queue     │  │                  │
       │           │ │ (Redis    │  │ • Leader election│
       │ Task defs │ │ Sorted    │  │ • Shard assign   │
       │ History   │ │ Sets)     │  │ • Config store   │
       │ Metadata  │ │           │  │                  │
       └───────────┘ │ Score =   │  └────────┬─────────┘
                     │ next_fire │           │
                     │ _time     │           │
                     └─────┬─────┘           │
                           │                 │
                           ▼                 ▼
┌──────────────────────────────────────────────────────────┐
│            Scheduler Core Cluster (3-5 nodes)            │
│                                                          │
│  ┌──────────────────────────────────────────────────┐    │
│  │              Scheduler Node #1 (LEADER)          │    │
│  │                                                  │    │
│  │  ┌──────────┐  ┌──────────┐  ┌──────────────┐   │    │
│  │  │ Timing   │  │ Dispatch │  │ Shard        │   │    │
│  │  │ Wheel    │  │ Engine   │  │ Manager      │   │    │
│  │  │          │  │          │  │              │   │    │
│  │  │ Tick     │  │ Fire     │  │ Assign task  │   │    │
│  │  │ every    │──►│ ready   │  │ partitions   │   │    │
│  │  │ 100ms    │  │ tasks    │  │ to nodes     │   │    │
│  │  │          │  │ → Kafka  │  │              │   │    │
│  │  └──────────┘  └──────────┘  └──────────────┘   │    │
│  └──────────────────────────────────────────────────┘    │
│                                                          │
│  ┌─────────────────┐  ┌─────────────────┐               │
│  │ Scheduler #2    │  │ Scheduler #3    │               │
│  │ (FOLLOWER)      │  │ (FOLLOWER)      │               │
│  │ Hot standby     │  │ Hot standby     │               │
│  │ Ready to take   │  │ Handles shard   │               │
│  │ over in < 3s    │  │ subset          │               │
│  └─────────────────┘  └─────────────────┘               │
└──────────────────────────┬───────────────────────────────┘
                           │ Kafka: task.dispatch.{partition}
                           ▼
┌──────────────────────────────────────────────────────────┐
│               Task Executor Pool                         │
│                                                          │
│  ┌────────────┐  ┌────────────┐  ┌────────────┐        │
│  │ Executor 1 │  │ Executor 2 │  │ Executor N │        │
│  │            │  │            │  │            │        │
│  │ Consume    │  │ Consume    │  │ Consume    │        │
│  │ from Kafka │  │ from Kafka │  │ from Kafka │        │
│  │ Execute    │  │ Execute    │  │ Execute    │        │
│  │ task logic │  │ task logic │  │ task logic │        │
│  │ Report     │  │ Report     │  │ Report     │        │
│  │ result     │  │ result     │  │ result     │        │
│  └────────────┘  └────────────┘  └────────────┘        │
│                                                          │
│  Task execution modes:                                   │
│  • HTTP callback (POST to registered webhook)            │
│  • Kafka message (publish to specified topic)            │
│  • gRPC call (invoke registered service method)          │
└──────────────────────────────────────────────────────────┘
```

### 4.2 Task Scheduling Flow

```
CREATE TASK:
  1. Client → POST /v1/tasks { cron: "*/5 * * * *", callback: "https://..." }
  2. API Service:
     a. Validate cron expression
     b. Compute next_fire_time
     c. INSERT into PostgreSQL (task definition)
     d. ZADD to Redis Sorted Set: score = next_fire_time_epoch_ms
     e. Return task_id

TICK (every 100ms on scheduler nodes):
  1. Timing Wheel advances → check current slot
  2. ZRANGEBYSCORE time_queue:{shard} 0 {now} LIMIT 1000
     → Retrieve all tasks with next_fire_time <= now
  3. For each ready task:
     a. ZREM (remove from queue atomically)
     b. Create TaskExecution record (status=DISPATCHED)
     c. Publish to Kafka topic [task.dispatch.{partition}]
     d. Compute next_fire_time (if recurring) → ZADD back to queue
  4. If ZREM fails (another node already took it) → skip (dedup)

EXECUTE:
  1. Executor consumes from Kafka
  2. Execute task (HTTP callback / Kafka message / gRPC)
  3. Report result back (Kafka topic [task.results])
  4. Scheduler updates execution history in PostgreSQL
  5. If execution fails → retry logic (configurable: max retries, backoff)
```

---

## 5. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Hierarchical Timing Wheel Implementation

**Bài toán:** Redis Sorted Set (ZRANGEBYSCORE) hoạt động tốt cho vài triệu keys, nhưng ở **10 triệu tasks**, mỗi tick (100ms) phải scan sorted set → latency tăng. Bạn cần cấu trúc dữ liệu tối ưu hơn.

**Yêu cầu:**
- Implement **Hierarchical Timing Wheel** (thuật toán của Kafka's Purgatory) trong Java:
  - Level 1: 1-second resolution, 60 slots (tasks fire within current minute)
  - Level 2: 1-minute resolution, 60 slots (tasks fire within current hour)
  - Level 3: 1-hour resolution, 24 slots (tasks fire within current day)
  - Overflow wheel cho tasks > 24h
- So sánh hiệu năng: Timing Wheel (O(1) insert, O(1) per-tick) vs Redis Sorted Set (O(log n) insert, O(log n + k) range query) vs Priority Queue (O(log n) insert, O(1) peek).
- Xử lý **timing wheel persistence**: Timing wheel là in-memory structure. Khi node restart, phải rebuild từ PostgreSQL. Thiết kế recovery strategy đảm bảo không miss bất kỳ task nào.
- Implement **tick compensation**: Nếu scheduler bị pause 2 giây (GC pause, process freeze), tất cả tasks scheduled trong 2 giây đó phải fire immediately khi scheduler recover, theo đúng thứ tự.

**Kiến thức cần chứng minh:** Timer data structures (Timing Wheel, Hashed Timing Wheel, Hierarchical Timing Wheel), Algorithmic complexity analysis, State recovery patterns, Kafka Purgatory design.

---

### 🔴 Challenge 2: Distributed Consensus & Shard Assignment

**Bài toán:** Scheduler cluster có 3-5 nodes. Tasks phải được **phân chia đều** giữa các nodes (sharding) để không node nào bị overload. Khi 1 node chết, tasks của nó phải được **reassigned trong < 3 giây** cho các nodes còn lại.

**Yêu cầu:**
- Implement **leader election** sử dụng etcd lease mechanism:
  - Leader: Manage shard assignment, handle rebalancing
  - Followers: Process assigned shards, ready to take over
- Thiết kế **consistent hashing** cho task-to-shard mapping:
  - Mỗi task thuộc 1 shard (hash(task_id) % num_shards)
  - Mỗi node "own" một tập shards
  - Khi node chết → shards reassigned, khi node join → shards rebalanced
  - Sử dụng **virtual nodes** để ensure balanced distribution
- Xử lý **split-brain scenario**: 2 nodes cùng nghĩ mình là leader → cùng fire task → duplicate execution. Thiết kế **fencing mechanism** (epoch-based fencing tokens).
- Implement **graceful shutdown**: Khi node biết mình sẽ shutdown (rolling update), phải drain assigned tasks trước khi release shards.

**Kiến thức cần chứng minh:** Distributed consensus (Raft via etcd), Consistent hashing, Fencing tokens, Split-brain prevention, Shard rebalancing strategies.

---

### 🔴 Challenge 3: Memory-Efficient Task Storage với JVM Off-Heap

**Bài toán:** 10 triệu task metadata in-memory (cho timing wheel lookup) × 500 bytes/task = **5 GB heap**. Với GC managing 5GB of long-lived objects (Old Generation), Full GC pauses sẽ rất dài.

**Yêu cầu:**
- Thiết kế **compact in-memory task representation**:
  - Minimize object overhead (Java object header = 12-16 bytes per object)
  - Sử dụng primitive arrays thay vì object arrays khi possible
  - Evaluate **record types** (Java 16+) và impact lên memory layout
- Implement **off-heap task index** sử dụng:
  - Chronicle Map (off-heap concurrent hash map) hoặc
  - Custom off-heap structure với sun.misc.Unsafe / MemorySegment (Foreign Memory API, JEP 454)
  - Serialization format: Chọn giữa Protobuf vs FlatBuffers vs custom binary format cho minimal (de)serialization overhead
- Benchmark: So sánh GC behavior (pause time, frequency) giữa:
  - All on-heap (HashMap<TaskId, TaskMeta>)
  - Hybrid (timing wheel on-heap, task metadata off-heap)
  - All off-heap (timing wheel + metadata off-heap)
- Thiết kế **memory-mapped file** backup cho off-heap data → instant recovery khi restart (skip DB rebuild).

**Kiến thức cần chứng minh:** JVM object layout (Compressed Oops, Object Alignment), Foreign Memory API (JEP 454), Off-heap data structures, Memory-mapped files, GC impact of long-lived object sets.

---

## 6. Lộ Trình Thực Thi (Milestones)

### Milestone 1: Single-Node Scheduler Core (Tuần 1-3)

- [ ] Project setup: Java 21 multi-module (Gradle)
- [ ] Timing Wheel implementation (hierarchical, 3 levels)
- [ ] Task API: Create, Update, Delete, Pause, Resume (Ktor REST)
- [ ] PostgreSQL schema: tasks, task_executions, task_history
- [ ] Redis integration: Sorted Set as secondary index
- [ ] Single-node scheduler loop: tick → scan → dispatch → compute next fire
- [ ] Task execution: HTTP callback mode
- [ ] **Deliverable:** Single-node scheduler handling 100K tasks, ±500ms accuracy

### Milestone 2: Distribution & Fault Tolerance (Tuần 4-6)

- [ ] etcd integration: Leader election + lease management
- [ ] Consistent hashing: Task sharding across nodes
- [ ] Shard assignment + rebalancing protocol
- [ ] Fencing mechanism (epoch-based) for duplicate prevention
- [ ] Graceful shutdown + drain protocol
- [ ] Multi-node integration tests: 3-node cluster
- [ ] **Deliverable:** 3-node scheduler cluster với < 3s failover

### Milestone 3: Scale & Memory Optimization (Tuần 7-9)

- [ ] Off-heap task storage (Foreign Memory API / Chronicle Map)
- [ ] Memory benchmark: on-heap vs off-heap vs hybrid
- [ ] Scale to 10M tasks: Memory profiling, GC analysis
- [ ] Kafka dispatch pipeline (exactly-once delivery)
- [ ] Retry logic: Configurable retry policy per task
- [ ] Load test: 100K task dispatches/second
- [ ] **Deliverable:** 10M-task scheduler with optimized memory footprint

### Milestone 4: Production Readiness (Tuần 10-12)

- [ ] SDK libraries (Java + Kotlin) cho client integration
- [ ] Task execution modes: HTTP, Kafka, gRPC
- [ ] Admin dashboard: Task management UI, execution timeline, cluster health
- [ ] Monitoring: Scheduling delay histogram, dispatch rate, execution success rate
- [ ] Chaos testing: Kill leader, network partition, etcd quorum loss
- [ ] Documentation: API docs, operational runbook, capacity planning guide
- [ ] **Deliverable:** Production scheduler platform used by internal teams

---

> [!IMPORTANT]
> **Tiêu chí đánh giá:** Load 10 triệu tasks (mix: 30% cron, 50% delayed, 20% one-time). Kill leader node. Trong < 3 giây, follower node phải take over. Trong suốt failover, **không task nào bị miss** (fire muộn OK nếu < 5s), và **không task nào fire duplicate** (cho at-most-once tasks). Tôi sẽ verify bằng execution log audit.
