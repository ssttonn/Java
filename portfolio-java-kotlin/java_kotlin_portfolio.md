**Part 0: Language Focus Card**

- **Core Languages:** Java 21+ & Kotlin 1.9+
- **Tooling:** Gradle, JFR (Java Flight Recorder), Async Profiler, ktlint
- **Hiring Stack:** Spring Boot 3, Spring WebFlux, Ktor, Hibernate/JPA, jOOQ, Apache Kafka, Redis, Testcontainers, OpenTelemetry
- **Mastery Backlog:** Virtual Threads (Project Loom), Kotlin Coroutines (Flow/Channels), JVM GC Tuning (ZGC/G1GC), Reactive Streams, Memory Model (Volatile, Atomics), Concurrency Utilities (Locks, Concurrent Collections).

---

**Part 1: Master Folder Tree**

```text
portfolio-java-kotlin/
├── 01-omnipayx/            # Global Payment Gateway (Java/Spring)
├── 02-omnicart/            # Flash Sale E-commerce Core (Kotlin/Ktor)
├── 03-chatflow/            # Real-time Messaging (Kotlin/Coroutines)
├── 04-streampulse/         # High-throughput Event Analytics (Java)
├── 05-logicore/            # Last-mile Routing Engine (Kotlin)
├── 06-voltcache/           # Distributed Edge Platform (Java/Netty)
├── 07-nexusidentity/       # CIAM Platform (Java/Spring Security)
├── 08-aerobook/            # Dynamic Booking System (Kotlin/Spring)
├── 09-ledgersync/          # Fintech Reconciliation (Java/jOOQ)
├── 10-auramedia/           # Video Transcoding & Delivery (Kotlin)
├── 11-gridiot/             # IoT Telemetry Ingestion (Java)
└── 12-zenithml/            # ML Model Serving (Kotlin)
```

---

**Part 2: Coverage Matrix**

| Project | Domain | Tier | Traffic | Scale | #Services | Docker/Compose | IaC | AWS compute | CI/CD | Architecture | SLO | Learning |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| OmniPayX | Payments | T1 | 10k TPS | Multi-Region | 4 | Yes | Terraform | EKS | GitHub Actions | Microservices | 99.99% | Idempotency, Transaction |
| OmniCart | Flash Sale | T2 | 500k RPS | Multi-AZ | 3 | Yes | Terraform | ECS Fargate | GitLab CI | Event-Driven | 99.95% | Redis, Concurrency |
| ChatFlow | Messaging | T3 | Massive | Multi-Region | 5 | Yes | Terraform | EKS | GitHub Actions | CQRS | 99.9% | WebSockets, Coroutines |
| StreamPulse | Data Analytics | T3 | Massive | Multi-AZ | 3 | Yes | Terraform | EC2 ASG | GitHub Actions | Streaming Pipeline | 99.9% | Kafka, Backpressure |
| LogiCore | Logistics | T2 | 100k RPS | Multi-AZ | 3 | Yes | Terraform | ECS Fargate | GitLab CI | Hexagonal | 99.95% | Graph algo, CPU bound |
| VoltCache | Edge/Platform | T2 | 500k RPS | Multi-Region | 2 | Yes | Terraform | EC2 ASG | GitHub Actions | Reverse Proxy | 99.99% | Netty, NIO, GC Tuning |
| NexusIdentity | IAM | T1 | 50k TPS | Multi-Region | 3 | Yes | Terraform | ECS Fargate | GitHub Actions | Microservices | 99.99% | Auth flows, Security |
| AeroBook | Booking | T1 | 20k TPS | Multi-AZ | 4 | Yes | Terraform | EKS | GitLab CI | Saga/Orchestration | 99.99% | Distributed Tx, jOOQ |
| LedgerSync | Fintech | T1 | 15k TPS | Multi-AZ | 3 | Yes | Terraform | ECS Fargate | GitHub Actions | Batch & Sync | 99.999%| Data integrity, RDBMS |
| AuraMedia | Media | T2 | 100k RPS | Multi-Region | 3 | Yes | Terraform | EC2 ASG | GitHub Actions | Worker Pool | 99.9% | I/O, File processing |
| GridIoT | Telemetry | T3 | Massive | Multi-AZ | 3 | Yes | Terraform | EKS | GitLab CI | Data Ingestion | 99.95% | Time-series, Batching |
| ZenithML | AI Platform | T2 | 50k RPS | Multi-AZ | 2 | Yes | Terraform | ECS Fargate | GitHub Actions | Model Serving | 99.9% | G1GC, Memory layout |

---

**Part 3: Portfolio Overview**

### 01 - OmniPayX (Global Payment Gateway) - ✅ Done (Estimated 2-3 weeks, Completed in 2 weeks)
- **Domain:** Payments / Fintech
- **Problem focus:** Ensuring no double-charging, integrating with external payment gateways.
- **Production posture:** Tier-1 core system, directly tied to revenue. Requires dedicated teams for integration and reconciliation.
- **Team ownership:** Payment Gateway Team (API/Routing), Bank Integration Team (Connectors), Risk Team (Fraud).
- **Traffic Profile:** 10k TPS write, peak during holidays.
- **Scale posture:** Multi-Region (Active-Active) for Disaster Recovery (DR).
- **SLOs:** 99.99% Availability, <500ms P99 Latency.
- **Architecture & DDD:** Microservices. Aggregates: Payment, Refund, Merchant.
- **Services & Components:** Payment API (Edge), Routing Engine, Stripe Connector, Fraud Checker.
- **Language Mastery:** Java Virtual Threads, ThreadLocal (for contexts), Idempotent keys.
- **Storage & Messaging:** PostgreSQL (ACID), Kafka (Events), Redis (Distributed Lock).
- **Patterns:** Idempotency Key, Circuit Breaker, Outbox Pattern.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Multi-stage build (JDK 21 builder -> JRE alpine), healthcheck `/actuator/health`.
  - **Compose:** Local PostgreSQL, Redis, Kafka, Zookeeper, WireMock for Stripe.
  - **Terraform:** Raw AWS resources for granular control (VPC, RDS Multi-AZ, MSK, EKS, WAF).
  - **AWS compute:** EKS. Given dozens of connectors with different banks, EKS facilitates complex deployments and provides good namespace isolation.
  - **CI/CD:** GitHub Actions with monorepo path-filtering and Helm Deployments (Staging + Prod with Manual Approvals).
  - **Secrets:** AWS Secrets Manager (Bank API keys).
- **Security & abuse:** Mutual TLS (mTLS), PCI-DSS compliance masking PAN.
- **Resilience & operability:** Circuit Breaker trips on faulty connectors, strict timeouts.
- **Cost & local-first:** Compose uses WireMock. EKS Spot for Fraud checker (stateless).
- **Core Challenges:** Idempotency, Data Consistency, External API flakiness.
- **Learning Outcomes:** Distributed Transactions, Outbox, EKS ecosystem.

### 02 - OmniCart (Flash Sale E-commerce Core)
- **Domain:** E-commerce
- **Problem focus:** Handling massive traffic spikes (thundering herd) during Flash Sales, avoiding overselling.
- **Production posture:** Requires strict capacity planning. System is isolated from standard cart to protect the core e-commerce engine.
- **Team ownership:** Campaign Team (Flash Sale configs), Checkout Team (Order fulfillment).
- **Traffic Profile:** 500k RPS read/write spikes within 1-2 minutes.
- **Scale posture:** Multi-AZ HA.
- **SLOs:** 99.95% Availability, <100ms P99 Latency (Redis).
- **Architecture & DDD:** Event-Driven. Aggregates: Campaign, Inventory, Order.
- **Services & Components:** Flash Sale API, Inventory Worker, Order Processor.
- **Language Mastery:** Kotlin Coroutines (for high concurrent requests), Atomics.
- **Storage & Messaging:** Redis (Primary for counters), PostgreSQL (Final state), RabbitMQ.
- **Patterns:** Token Bucket (Rate limiting), LUA Scripting (Redis atomic decrement).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Multi-stage, distroless image.
  - **Compose:** Redis Cluster, RabbitMQ, PostgreSQL.
  - **Terraform:** VPC, ElastiCache (Redis), RDS, ECS.
  - **AWS compute:** ECS Fargate. Suitable for rapid scaling up/down during flash sales without managing EC2 nodes.
  - **CI/CD:** GitLab CI.
  - **Secrets:** IAM Roles for Service Accounts.
- **Security & abuse:** Bot detection, IP Rate Limiting.
- **Resilience & operability:** Graceful degradation (returning "out of stock" early instead of timing out).
- **Cost & local-first:** ECS auto-scales down to 0 when no campaign is active.
- **Core Challenges:** Overselling, Thundering Herd, Distributed Locking.
- **Learning Outcomes:** Redis LUA, High concurrency Kotlin.

### 03 - ChatFlow (Massively Concurrent Real-time Messaging)
- **Domain:** Communication / Social
- **Problem focus:** Managing millions of WebSocket connections, fan-out messaging in group chats.
- **Production posture:** Complex pub/sub architecture requiring a dedicated infrastructure team for the websocket gateway.
- **Team ownership:** Edge Team (WebSocket gateways), Chat Core Team (Message persistence).
- **Traffic Profile:** Massive persistent connections, high fan-out (1 message -> 10,000 users).
- **Scale posture:** Multi-Region (Geo-routing to the closest user).
- **SLOs:** 99.9% Uptime, Delivery < 200ms.
- **Architecture & DDD:** CQRS. Aggregates: Channel, Message, Presence.
- **Services & Components:** Connection Manager (Edge), Message Router, History Store, Presence Service.
- **Language Mastery:** Kotlin Coroutines (Channels, SharedFlow), Non-blocking I/O.
- **Storage & Messaging:** ScyllaDB/Cassandra (Time-series messages), Kafka (Router), Redis (Presence).
- **Patterns:** Pub/Sub, Fan-out on Write.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** JRE 21 with specific GC flags (ZGC).
  - **Compose:** Cassandra (local), Kafka, Redis.
  - **Terraform:** VPC, EKS, MSK.
  - **AWS compute:** EKS. Efficiently manages tens of thousands of websocket pods, utilizes K8s Ingress (ALB) for sticky sessions.
  - **CI/CD:** GitHub Actions.
  - **Secrets:** AWS Secrets Manager.
- **Security & abuse:** Conceptual E2E Encryption, Spam filter.
- **Resilience & operability:** Connection draining, reconnect storm handling.
- **Cost & local-first:** Optimize memory per connection.
- **Core Challenges:** Connection management, GC pauses on large heaps, Fan-out lag.
- **Learning Outcomes:** WebSockets, Coroutines Flow, ZGC.

### 04 - StreamPulse (High-throughput Event Analytics)
- **Domain:** Data Platform
- **Problem focus:** Real-time ingestion and processing of logs/events from millions of clients.
- **Production posture:** Core data pipeline, strictly no data loss, requires backpressure.
- **Team ownership:** Data Platform Team.
- **Traffic Profile:** Massive write throughput.
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.9% Ingestion Uptime, P99 < 50ms ingestion latency.
- **Architecture & DDD:** Streaming Pipeline (Conceptual Kafka Streams / Flink but with custom Java code).
- **Services & Components:** Ingestion API, Stream Processor, Aggregator, S3 Archiver.
- **Language Mastery:** Java Reactive Streams (Project Reactor), Backpressure handling, Memory mapped files.
- **Storage & Messaging:** Kafka, ClickHouse (Analytics), S3.
- **Patterns:** Write-Ahead Log, Batching.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Ubuntu base, open ports for JMX profiling.
  - **Compose:** Kafka, ClickHouse, MinIO.
  - **Terraform:** MSK, EC2 ASG, S3.
  - **AWS compute:** EC2 ASG. Optimizes I/O and Network bandwidth, provides total control over instance types (e.g., I3/I4 instances).
  - **CI/CD:** GitHub Actions.
  - **Secrets:** IAM Instance Profile.
- **Security & abuse:** API Key authentication at the Edge.
- **Resilience & operability:** Dead Letter Queue (Kafka), Lag monitoring.
- **Cost & local-first:** Batching to S3 to reduce hot storage costs.
- **Core Challenges:** Backpressure, Kafka partition skew, Memory optimization.
- **Learning Outcomes:** Reactive Streams, Kafka internals, EC2 tuning.

### 05 - LogiCore (Last-mile Delivery Routing Engine)
- **Domain:** Logistics
- **Problem focus:** Optimizing delivery routes (VRP - Vehicle Routing Problem), highly CPU intensive.
- **Production posture:** Backend system serving drivers, requiring continuous map data updates.
- **Team ownership:** Routing Team (Algorithm), Driver App Team (API).
- **Traffic Profile:** 100k RPS (driver location updates), CPU-intensive routing requests.
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.95% Availability, Routing response < 2s.
- **Architecture & DDD:** Hexagonal Architecture. Aggregates: Route, Vehicle, Waypoint.
- **Services & Components:** Location Ingestion, Routing Engine (Worker), Map Data Service.
- **Language Mastery:** Kotlin, CPU cache optimization, Data structures (Graph).
- **Storage & Messaging:** PostgreSQL (PostGIS), RabbitMQ.
- **Patterns:** Scatter-Gather (for routing algorithms).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Multi-stage, build native C++ libs if needed.
  - **Compose:** PostGIS, RabbitMQ.
  - **Terraform:** ECS Fargate, RDS.
  - **AWS compute:** ECS Fargate. Worker scaling based on queue length (SQS/RabbitMQ), easily manages independent computational tasks.
  - **CI/CD:** GitLab CI.
  - **Secrets:** Parameter Store.
- **Security & abuse:** Driver token validation.
- **Resilience & operability:** Fallback to simple routing (Google Maps API) if the engine crashes.
- **Cost & local-first:** Fargate Spot for background routing workers.
- **Core Challenges:** CPU Bound tasks, JIT warmup, Graph processing.
- **Learning Outcomes:** Profiling (JFR), Hexagonal, Compute scaling.

### 06 - VoltCache (Distributed Edge Rate Limiting)
- **Domain:** Platform / Edge
- **Problem focus:** API Gateway acting as a DDoS shield, global rate limiting with ultra-low latency.
- **Production posture:** Sits in front of all infrastructure, every request passes through here. Fail open/close strategy required.
- **Team ownership:** Platform Edge Team.
- **Traffic Profile:** 500k RPS, latency overhead < 5ms.
- **Scale posture:** Multi-Region (Global Edge).
- **SLOs:** 99.99% Uptime, P99 overhead < 10ms.
- **Architecture & DDD:** Reverse Proxy.
- **Services & Components:** Gateway Node, Global Config Sync.
- **Language Mastery:** Java NIO, Netty, Off-heap memory, Zero-copy.
- **Storage & Messaging:** Redis (Global counters), etcd/Consul (Config).
- **Patterns:** Sliding Window log, Token Bucket, Gossip protocol (conceptual).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** JRE distroless, JVM args for low pause GC.
  - **Compose:** Gateway, Redis, Consul.
  - **Terraform:** EC2 ASG, NLB, Global Accelerator.
  - **AWS compute:** EC2 ASG behind a Network Load Balancer (NLB). Requires OS kernel networking control (sysctl, TCP backlog) making EC2 mandatory.
  - **CI/CD:** GitHub Actions.
  - **Secrets:** AWS Secrets Manager.
- **Security & abuse:** WAF integration, IP Blocklist.
- **Resilience & operability:** Fail open (if Redis dies, let requests pass but apply local limits).
- **Cost & local-first:** Optimize cross-AZ data transfer.
- **Core Challenges:** GC Pauses, Network I/O, Distributed Counters.
- **Learning Outcomes:** Netty, NIO, G1GC/ZGC.

### 07 - NexusIdentity (CIAM Platform)
- **Domain:** Security / Identity
- **Problem focus:** User Management, OAuth2/OIDC, Multi-tenant authentication.
- **Production posture:** Core security, strict audit logging.
- **Team ownership:** IAM Team.
- **Traffic Profile:** 50k TPS (Token validation).
- **Scale posture:** Multi-Region.
- **SLOs:** 99.99% Availability.
- **Architecture & DDD:** Microservices. Aggregates: User, Tenant, Policy.
- **Services & Components:** Auth Server, User Profile, Audit Logger.
- **Language Mastery:** Java, Spring Security internals, Cryptography (JCA).
- **Storage & Messaging:** PostgreSQL, Redis (Session), Kafka (Audit).
- **Patterns:** JWT, JWKS, OAuth2 flows.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Multi-stage, strict user permissions.
  - **Compose:** PostgreSQL, Redis.
  - **Terraform:** ECS Fargate, RDS, KMS.
  - **AWS compute:** ECS Fargate. Simple, secure, and easier for compliance.
  - **CI/CD:** GitHub Actions (Add SAST/DAST security scanning steps).
  - **Secrets:** AWS KMS, Secrets Manager.
- **Security & abuse:** Brute-force protection, Password hashing (Argon2), MFA.
- **Resilience & operability:** Long-term JWKS caching, Auth server local cache.
- **Cost & local-first:** Optimize token size.
- **Core Challenges:** Security loopholes, Session management, Multi-tenancy.
- **Learning Outcomes:** Spring Security, OAuth2, Cryptography.

### 08 - AeroBook (Dynamic Flight Booking System)
- **Domain:** Travel
- **Problem focus:** Flight booking (Distributed Transactions), dynamic price queries.
- **Production posture:** Requires absolute data consistency (tickets/seats).
- **Team ownership:** Inventory Team (Seats), Booking Team, Pricing Team.
- **Traffic Profile:** 20k TPS (Searches), 500 TPS (Bookings).
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.99% Availability.
- **Architecture & DDD:** Orchestration/Saga. Aggregates: Flight, Booking, Ticket.
- **Services & Components:** Search API, Booking Orchestrator, Seat Inventory, Pricing Engine.
- **Language Mastery:** Kotlin, jOOQ (Type-safe SQL), Saga state machine.
- **Storage & Messaging:** PostgreSQL (Primary), Elasticsearch (Search), RabbitMQ.
- **Patterns:** Saga (Orchestration), CQRS (Search vs Book).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Multi-stage.
  - **Compose:** PostgreSQL, ES, RabbitMQ.
  - **Terraform:** EKS, RDS, OpenSearch.
  - **AWS compute:** EKS. Diverse services, complex Elasticsearch/OpenSearch integration required.
  - **CI/CD:** GitLab CI.
  - **Secrets:** Vault / AWS SM.
- **Security & abuse:** Scraping protection for the Search API.
- **Resilience & operability:** Saga rollbacks (Compensating transactions).
- **Cost & local-first:** Cache pricing to reduce load on the Pricing Engine.
- **Core Challenges:** Distributed Transactions, Concurrency control on seats (Optimistic Locking).
- **Learning Outcomes:** Saga Pattern, jOOQ, Optimistic Locking.

### 09 - LedgerSync (Fintech Reconciliation)
- **Domain:** Fintech
- **Problem focus:** Transaction reconciliation involving millions of records nightly.
- **Production posture:** Data integrity is the highest priority, batch processing.
- **Team ownership:** Ledger Team, Finance Ops.
- **Traffic Profile:** 15k TPS live write, millions of rows for batch read/write.
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.999% Data Integrity, Batches completed before 6 AM.
- **Architecture & DDD:** Batch & Sync. Aggregates: Account, Transaction, Entry.
- **Services & Components:** Ledger API, Batch Job Processor, Reconciliation Engine.
- **Language Mastery:** Java, JDBC Batching, Chunk processing.
- **Storage & Messaging:** PostgreSQL (Master Ledger).
- **Patterns:** Double-entry bookkeeping.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** JRE, memory optimized for batching.
  - **Compose:** PostgreSQL.
  - **Terraform:** ECS, RDS, EventBridge (Cron).
  - **AWS compute:** ECS Fargate (Task) for Batch jobs triggered by EventBridge. Highly cost-effective for batch processing.
  - **CI/CD:** GitHub Actions.
  - **Secrets:** SM.
- **Security & abuse:** Immutable records (Append-only).
- **Resilience & operability:** Job restartability (Idempotent batch steps).
- **Cost & local-first:** Fargate spins up at night, tears down when done.
- **Core Challenges:** RDBMS tuning, Bulk inserts, Lock contention.
- **Learning Outcomes:** SQL optimization, Spring Batch / Chunking, ACID.

### 10 - AuraMedia (Video Transcoding & Delivery)
- **Domain:** Media / Streaming
- **Problem focus:** Processing heavy files (Video chunking), CPU/Memory-intensive transcoding.
- **Production posture:** Large worker pool system, managing long-running async job states.
- **Team ownership:** Media Processing Team, Content Delivery Team.
- **Traffic Profile:** 100k RPS (Video read), thousands of file uploads/day.
- **Scale posture:** Multi-Region (for CDN delivery).
- **SLOs:** 99.9% Uptime, Video start time < 1s.
- **Architecture & DDD:** Worker Pool. Aggregates: Asset, TranscodeJob.
- **Services & Components:** Upload API, Job Manager, Transcoder Workers, Delivery API.
- **Language Mastery:** Kotlin (Coroutines for I/O), Java Process API (calling FFmpeg).
- **Storage & Messaging:** S3 (Video storage), SQS (Job queue), DynamoDB (Job state).
- **Patterns:** Claim Check (passing only URLs through SQS).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Base image containing FFmpeg.
  - **Compose:** LocalStack (S3, SQS, DynamoDB).
  - **Terraform:** EC2 ASG, S3, SQS, CloudFront.
  - **AWS compute:** EC2 ASG. Requires C5/C6i (Compute optimized) instance types to run FFmpeg. Fargate is not cost-effective for long-running transcoding.
  - **CI/CD:** GitHub Actions.
  - **Secrets:** IAM.
- **Security & abuse:** Presigned URLs (Upload/Download).
- **Resilience & operability:** SQS Visibility Timeout for handling dead jobs.
- **Cost & local-first:** EC2 Spot Instances for workers (with the ability to resume jobs).
- **Core Challenges:** Large File I/O, Long-running tasks, Process management.
- **Learning Outcomes:** AWS SQS, S3 Presigned URL, ProcessBuilder.

### 11 - GridIoT (IoT Telemetry Ingestion)
- **Domain:** IoT
- **Problem focus:** Ingesting time-series data from millions of devices.
- **Production posture:** Write-heavy, data retention policies required.
- **Team ownership:** Device Platform Team.
- **Traffic Profile:** Massive write (MQTT/HTTP), Time-series queries.
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.95% Availability.
- **Architecture & DDD:** Data Ingestion Pipeline.
- **Services & Components:** MQTT Broker Bridge, Ingestion Service, Alerting Engine.
- **Language Mastery:** Java, Virtual Threads (handling tens of thousands of connections).
- **Storage & Messaging:** InfluxDB / Timestream (Time-series DB), Kafka.
- **Patterns:** Time-window aggregation.
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Distroless.
  - **Compose:** Mosquitto (MQTT), Kafka, InfluxDB.
  - **Terraform:** EKS, MSK, Timestream.
  - **AWS compute:** EKS. Handles stateful MQTT connections and auto-scaling ingestion pods.
  - **CI/CD:** GitLab CI.
  - **Secrets:** K8s Secrets.
- **Security & abuse:** Device certificates (mTLS).
- **Resilience & operability:** Kafka buffer when DB is slow.
- **Cost & local-first:** Rollup old data (Downsampling).
- **Core Challenges:** Time-series cardinality, Write optimization.
- **Learning Outcomes:** Time-series DB, MQTT, Virtual Threads.

### 12 - ZenithML (ML Model Serving Platform)
- **Domain:** AI Platform
- **Problem focus:** Providing inference APIs for ML models, requiring strict memory management.
- **Production posture:** Bridge between Data Science (Python) and Backend (Java).
- **Team ownership:** AI Platform Team.
- **Traffic Profile:** 50k RPS, Large payload (Tensors).
- **Scale posture:** Multi-AZ.
- **SLOs:** 99.9% Uptime, Latency < 200ms.
- **Architecture & DDD:** Model Serving.
- **Services & Components:** Inference Gateway, Model Predictor (ONNX Runtime in Java).
- **Language Mastery:** Kotlin, JNI/ONNX integration, Off-heap memory, G1GC tuning.
- **Storage & Messaging:** S3 (Model registry), Redis (Feature Cache).
- **Patterns:** Sidecar (if the ML model runs in its own container).
- **DevOps / Docker / IaC / AWS compute / CI-CD:**
  - **Docker:** Base image containing ONNX C++ libs.
  - **Compose:** Redis, Mock S3.
  - **Terraform:** ECS Fargate, S3.
  - **AWS compute:** ECS Fargate (running CPU inference) or EC2 (if GPU - Inferentia is needed). Assuming CPU-based ONNX: Fargate is sufficient.
  - **CI/CD:** GitHub Actions (Model fetch during CI).
  - **Secrets:** IAM.
- **Security & abuse:** API Keys, Payload size limits.
- **Resilience & operability:** Model fallback (rule-based if ML times out).
- **Cost & local-first:** Cache prediction results.
- **Core Challenges:** JNI Overhead, Off-heap memory leaks, Large payload parsing.
- **Learning Outcomes:** ONNX Runtime Java, Memory management, CPU profiling.
