# SDD #5: High-Performance API Gateway & Service Mesh Control Plane

**Domain:** Infrastructure / API Management
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Java 21 (data plane) + Kotlin (control plane)

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **API Gateway** tự phát triển (in-house) thay thế cho Kong/Envoy, tối ưu cho kiến trúc microservices nội bộ (200+ services). Lý do tự build: Cần custom logic phức tạp (multi-tenant auth, dynamic routing dựa trên ML model, real-time A/B testing traffic splitting) mà off-the-shelf gateways không support tốt.

Gateway phải xử lý:
- **Reverse Proxy:** Route traffic đến đúng upstream service
- **Authentication & Authorization:** JWT validation, OAuth2, API key management
- **Rate Limiting:** Per-client, per-endpoint, global
- **Circuit Breaking:** Protect upstream services khỏi cascade failure
- **Request/Response Transformation:** Header manipulation, body transformation, protocol translation (REST ↔ gRPC)
- **Dynamic Configuration:** Route rules, rate limit configs thay đổi mà KHÔNG cần restart gateway
- **Real-time Analytics:** Request metrics, error rates, latency percentiles per route

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Throughput** | ≥ 150,000 RPS per gateway instance |
| **Added Latency (p50)** | < 1ms (gateway overhead, không tính upstream) |
| **Added Latency (p99)** | < 5ms |
| **Availability** | 99.999% |
| **Config Reload** | < 100ms, zero-downtime |
| **Memory per connection** | < 2KB (support 500K concurrent connections) |
| **Upstream Health Check** | Detect unhealthy upstream trong < 5 giây |

> [!WARNING]
> Added latency p99 < 5ms nghĩa là gateway **không được phép** allocate objects đáng kể trên hot path. Mỗi HTTP request qua gateway phải có near-zero allocation. Đây là bài toán **mechanical sympathy** cực đoan.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 (data plane — zero-allocation hot path) + Kotlin (control plane API) |
| **Network Layer** | Netty 4.x (direct NIO, ChannelHandler pipeline) HOẶC io_uring (via netty-incubator-transport-io_uring) |
| **HTTP Parser** | Custom hoặc Netty's built-in (tuned) |
| **Configuration Store** | etcd (dynamic config, route rules) |
| **Metrics** | Micrometer + Prometheus (in-process, lock-free counters) |
| **Service Discovery** | Kubernetes API / Consul / etcd |
| **Control Plane API** | Ktor 3.x (admin API cho route management) |
| **Protocol Support** | HTTP/1.1, HTTP/2, gRPC, WebSocket |
| **TLS** | OpenSSL via Netty's native SSL (BoringSSL) |

---

## 4. Kiến Trúc Hệ Thống & Data Flow

### 4.1 Gateway Internal Architecture

```
┌──────────────────────────────────────────────────────────────┐
│                    API Gateway Instance                       │
│                                                              │
│  ┌────────────────────────────────────────────────────────┐  │
│  │                 Netty Event Loop Group                  │  │
│  │                                                        │  │
│  │  Boss Group (1 thread)  ──►  Accept connections        │  │
│  │  Worker Group (N threads) ──►  Process I/O             │  │
│  │  (N = CPU cores, pinned to core, no context switch)    │  │
│  └────────────────────────────────────────────────────────┘  │
│                           │                                   │
│                           ▼                                   │
│  ┌────────────────────────────────────────────────────────┐  │
│  │              Inbound Channel Pipeline                   │  │
│  │                                                        │  │
│  │  ┌─────────┐  ┌──────────┐  ┌───────────────────────┐ │  │
│  │  │ TLS     │  │ HTTP     │  │ Request Decoder       │ │  │
│  │  │ Handler │─►│ Codec    │─►│ (zero-copy parsing)   │ │  │
│  │  │ (Native)│  │          │  │                       │ │  │
│  │  └─────────┘  └──────────┘  └───────────┬───────────┘ │  │
│  │                                          │             │  │
│  │  ┌──────────────────────────────────────────────────┐  │  │
│  │  │              Filter Chain (ordered)               │  │  │
│  │  │                                                  │  │  │
│  │  │  1. RateLimitFilter   ──► Token bucket check     │  │  │
│  │  │  2. AuthFilter        ──► JWT validate           │  │  │
│  │  │  3. RouterFilter      ──► Match route rules      │  │  │
│  │  │  4. CircuitBreaker    ──► Check upstream health   │  │  │
│  │  │  5. LoadBalancer      ──► Select upstream node    │  │  │
│  │  │  6. TransformFilter   ──► Header/body transform  │  │  │
│  │  │  7. RetryFilter       ──► Retry policy           │  │  │
│  │  │  8. MetricsFilter     ──► Record latency/status  │  │  │
│  │  └──────────────────────────────────────────────────┘  │  │
│  │                          │                             │  │
│  │                          ▼                             │  │
│  │  ┌──────────────────────────────────────────────────┐  │  │
│  │  │         Upstream Connection Pool                  │  │  │
│  │  │                                                  │  │  │
│  │  │  Per-upstream-service connection pool:            │  │  │
│  │  │  • HTTP/2 multiplexing (single conn per host)    │  │  │
│  │  │  • Connection keepalive + health check           │  │  │
│  │  │  • Circuit breaker state per upstream             │  │  │
│  │  └──────────────────────────────────────────────────┘  │  │
│  └────────────────────────────────────────────────────────┘  │
│                                                              │
│  ┌────────────────────────────────────────────────────────┐  │
│  │              Control Plane (separate thread pool)       │  │
│  │                                                        │  │
│  │  • etcd watcher: route config updates → hot reload     │  │
│  │  • Admin REST API (Ktor): CRUD routes, rate limits     │  │
│  │  • Service discovery sync (K8s/Consul)                 │  │
│  │  • Health check scheduler                              │  │
│  │  • Metrics aggregation + export                        │  │
│  └────────────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────────────┘
```

### 4.2 Request Processing Flow

```
1. Client TCP connection → TLS handshake (BoringSSL native, < 1ms)
2. HTTP request parsed (Netty HttpObjectDecoder, zero-copy ByteBuf)
3. Filter Chain execution (all in same event loop thread — NO thread switching):

   RateLimitFilter:
     • Lookup: ConcurrentHashMap<ClientId, TokenBucket>
     • Token bucket algorithm (lock-free, AtomicLong-based)
     • If rejected → return 429 immediately

   AuthFilter:
     • JWT signature verify (cached public keys, in-process)
     • Extract claims, attach to request context
     • If invalid → return 401 immediately

   RouterFilter:
     • Trie-based route matching (prefix tree, O(path_length))
     • Support: exact match, prefix match, regex match, header-based
     • Route config loaded from etcd, cached in-memory

   CircuitBreakerFilter:
     • Check upstream circuit state (CLOSED/OPEN/HALF_OPEN)
     • If OPEN → return 503 immediately (fail-fast)
     • Sliding window error rate tracking (lock-free ring buffer)

   LoadBalancerFilter:
     • Algorithm: Weighted Round Robin / Least Connections / P2C
     • Select healthy upstream instance
     • Support: sticky sessions, canary routing, A/B split

   ProxyHandler:
     • Forward request to upstream (HTTP/2 multiplexed connection)
     • Stream response back to client (streaming, NOT buffering)
     • Track upstream latency

   MetricsFilter (post-processing):
     • Record: latency, status code, upstream, route
     • Lock-free histogram (HDR Histogram)
     • Prometheus exposition

4. Response flows back through pipeline → client
   Total gateway overhead target: < 1ms p50, < 5ms p99
```

### 4.3 Dynamic Configuration Flow

```
Admin ──POST /admin/routes──► Control Plane API
  │
  ▼
etcd ──watch──► All Gateway Instances
  │
  ▼
Gateway receives config update:
  1. Parse new route config
  2. Build new RouteTable (immutable)
  3. Atomic swap: routeTableRef.set(newTable)  ← volatile write
  4. Old RouteTable becomes garbage (collected on next GC)
  5. Zero-downtime: In-flight requests use old table, new requests use new table
  Total reload time: < 100ms
```

---

## 5. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Zero-Allocation Request Processing Pipeline

**Bài toán:** Ở 150K RPS, nếu mỗi request allocate 5KB Java objects, bạn generate **750MB/second garbage**. Ngay cả ZGC cũng sẽ struggle. Gateway hot path phải có **near-zero allocation**.

**Yêu cầu:**
- Implement **object pooling** cho tất cả per-request objects:
  - `RequestContext` pool (Recycler pattern từ Netty)
  - `ByteBuf` pooling (Netty's PooledByteBufAllocator, tuned)
  - Header map pool (reuse char arrays, avoid String allocation)
- **Zero-copy proxying**: Request body từ client → upstream mà KHÔNG copy bytes. Sử dụng Netty's `CompositeByteBuf` hoặc `FileRegion` (sendfile syscall).
- **String avoidance trên hot path**: Route matching, header lookup — tất cả phải operate trên raw bytes (ByteBuf) hoặc cached CharSequence, không tạo String objects.
- Sử dụng **JFR (Java Flight Recorder)** để đo allocation rate trên hot path. Target: < 100 bytes allocated per request trên hot path.
- Implement **escape analysis-friendly code patterns**: Ensure JIT compiler có thể scalar replace objects (avoid object escaping method scope unnecessarily).

**Kiến thức cần chứng minh:** JVM JIT compilation (C2 compiler, escape analysis, scalar replacement), Netty ByteBuf lifecycle, Object pooling patterns, Allocation profiling methodology (JFR, async-profiler allocation mode).

---

### 🔴 Challenge 2: Lock-Free Data Structures cho Concurrent Filter Chain

**Bài toán:** Mọi filter trong chain (rate limiter, circuit breaker, metrics) phải access shared mutable state (counters, histograms, circuit state) từ **multiple Netty event loop threads đồng thời** mà KHÔNG dùng locks (lock sẽ gây context switch → latency spike).

**Yêu cầu:**
- Implement **lock-free token bucket rate limiter**:
  - Sử dụng `AtomicLong` cho token count + last_refill_time
  - CAS (Compare-And-Swap) loop cho token consumption
  - Handle ABA problem nếu có
  - Per-client rate limit state: `ConcurrentHashMap<ClientId, AtomicTokenBucket>`
- Implement **lock-free circuit breaker**:
  - Sliding window error tracking sử dụng **circular buffer** (fixed-size array + AtomicInteger index)
  - State transitions (CLOSED → OPEN → HALF_OPEN) sử dụng `AtomicReference` CAS
  - No locks, no synchronized blocks
- Implement **lock-free metrics collection**:
  - Latency histogram: HdrHistogram (already lock-free) hoặc custom implementation
  - Counter: `LongAdder` (striped counter, better than AtomicLong under high contention)
  - Avoid false sharing: `@Contended` annotation hoặc manual padding
- **Prove correctness:** Write concurrent stress tests (JCStress hoặc custom) demonstrating no race conditions, no lost updates, no torn reads.

**Kiến thức cần chứng minh:** Java Memory Model (happens-before, volatile, CAS semantics), Lock-free algorithm design, False sharing & cache line padding, `sun.misc.Contended`, JCStress framework, Concurrent data structure verification.

---

### 🔴 Challenge 3: Netty Event Loop Tuning & io_uring Integration

**Bài toán:** Netty mặc định sử dụng epoll (Linux) hoặc kqueue (macOS). Với 150K RPS và 500K concurrent connections, event loop thread utilization rất cao. Bạn cần tối ưu Netty internals và evaluate io_uring (Linux 5.1+) cho higher throughput.

**Yêu cầu:**
- **Netty tuning** chi tiết:
  - Event loop thread count optimization: `N = CPU cores` hay `N = CPU cores × 2`? Benchmark both.
  - `SO_REUSEPORT`: Enable multiple accept threads → avoid accept lock contention
  - TCP tuning: `TCP_NODELAY`, `SO_RCVBUF`, `SO_SNDBUF` sizing
  - `ChannelOption.ALLOCATOR`: PooledByteBufAllocator tuning (arena count, chunk size, cache sizes)
  - Pipeline handler ordering optimization (minimize handler count on hot path)
- **io_uring evaluation** (Linux only):
  - Benchmark `netty-incubator-transport-io_uring` vs `netty-transport-native-epoll`
  - Understand io_uring advantages: Fewer syscalls (batched submission), kernel-side polling
  - Document: tại throughput nào io_uring beats epoll? Breakeven point?
- **Connection management**:
  - HTTP/2 multiplexing cho upstream connections (reduce connection count)
  - Connection pool sizing: Tính toán optimal pool size dựa trên upstream latency và RPS
  - Idle connection reaping + keepalive strategy
  - Handle connection storm (thundering herd khi upstream recovers sau outage)
- **Thread affinity**: Pin event loop threads to CPU cores (taskset / cpu_affinity) → eliminate cache misses from thread migration. Measure impact.

**Kiến thức cần chứng minh:** Netty architecture (EventLoopGroup, Channel pipeline, ByteBuf allocator), Linux I/O models (epoll vs io_uring), TCP stack tuning, CPU cache hierarchy & thread affinity, Kernel bypass networking concepts.

---

## 6. Lộ Trình Thực Thi (Milestones)

### Milestone 1: Basic Reverse Proxy (Tuần 1-3)

- [ ] Project setup: Java 21 + Kotlin multi-module
- [ ] Netty server: Accept HTTP/1.1 connections, parse requests
- [ ] Route matching: Trie-based router with static config (YAML file)
- [ ] Proxy handler: Forward to upstream, stream response back
- [ ] Connection pooling cho upstreams (HTTP/1.1 keepalive)
- [ ] Basic filters: Logging, Metrics (simple counters)
- [ ] Benchmark: Baseline throughput measurement
- [ ] **Deliverable:** Functional reverse proxy handling 50K RPS

### Milestone 2: Filter Chain & Core Features (Tuần 4-6)

- [ ] Lock-free rate limiter (token bucket per client)
- [ ] JWT authentication filter
- [ ] Circuit breaker (lock-free sliding window)
- [ ] Load balancer: Weighted Round Robin + Least Connections
- [ ] HTTP/2 support (client-facing + upstream)
- [ ] Request/response transformation (header manipulation)
- [ ] Metrics: HDR Histogram latency tracking, Prometheus export
- [ ] **Deliverable:** Feature-complete gateway with lock-free filters

### Milestone 3: Dynamic Configuration & Performance (Tuần 7-9)

- [ ] etcd integration: Dynamic route configuration
- [ ] Hot reload: Atomic config swap, zero-downtime
- [ ] Control Plane API (Ktor): Admin CRUD for routes, rate limits
- [ ] Service discovery integration (Kubernetes API)
- [ ] Zero-allocation optimization: Object pooling, zero-copy proxy
- [ ] JFR profiling: Measure allocation rate per request
- [ ] Benchmark: Target 150K RPS, p99 < 5ms added latency
- [ ] **Deliverable:** Dynamically configurable gateway at target performance

### Milestone 4: Production Grade (Tuần 10-12)

- [ ] gRPC proxy support (HTTP/2 + Protobuf pass-through)
- [ ] WebSocket proxy support
- [ ] TLS: BoringSSL native, certificate hot reload (SNI-based)
- [ ] io_uring evaluation (Linux benchmark)
- [ ] Chaos testing: Upstream failures, connection storms, config corruption
- [ ] JCStress tests cho lock-free data structures
- [ ] Kubernetes deployment: HPA, health probes, graceful shutdown
- [ ] Admin dashboard: Real-time route metrics, circuit breaker states
- [ ] **Deliverable:** Production-grade API gateway passing performance & correctness tests

---

> [!IMPORTANT]
> **Tiêu chí đánh giá:** Benchmark sử dụng `wrk2` (constant throughput mode): 150K RPS, 30-second sustained load, 1000 concurrent connections. Yêu cầu: **p99 added latency < 5ms**, **zero errors**, **allocation rate < 100 bytes/request trên hot path** (measured by JFR). Tôi cũng sẽ kill 1 upstream service và verify circuit breaker opens within 5 seconds + closes khi service recovers.
