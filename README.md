# 🚀 Advanced Backend Engineering Portfolio

Portfolio này bao gồm 12 dự án cấp độ Production, tập trung vào việc giải quyết các bài toán về Concurrency, Ultra-Low Latency, High Throughput và Distributed Systems trong hệ sinh thái JVM. 

Các dự án này được thiết kế để chứng minh năng lực ở tầm vóc **Senior / Staff Backend Engineer**.

## 📋 Danh Sách Dự Án & Tech Stack Nổi Bật

| Dự Án | Domain | Tech Stack Lõi | Kỹ Thuật Đáng Chú Ý |
|---|---|---|---|
| [1. Real-time Payment Engine](./01-payment-engine/README.md) | Fintech | Kotlin, Java 21, Spring Boot, Kafka, PostgreSQL | GC Tuning, Saga Pattern, Virtual Threads |
| [2. Real-time Analytics](./02-realtime-analytics/README.md) | Data Eng | Java 21, Kafka Streams, Cassandra, ClickHouse | Off-heap Memory, Exactly-Once Semantics |
| [3. Flash Sale Engine](./03-flash-sale-engine/README.md) | E-commerce | Kotlin, Ktor, Redis Cluster, Kafka | Lua Scripts, Rate Limiting, Bot Detection |
| [4. Task Scheduler](./04-distributed-scheduler/README.md) | Platform | Java 21, etcd, Redis, PostgreSQL | Hierarchical Timing Wheel, Consensus |
| [5. API Gateway](./05-api-gateway/README.md) | Infra | Java 21, Netty, etcd, Micrometer | Zero-allocation, Lock-free Data Structures |
| [6. AI/LLM Gateway](./06-llm-gateway/README.md) | LLMOps | Kotlin Coroutines, Milvus/Qdrant, Redis | SSE Streaming, Semantic Caching |
| [7. Ride Matching Engine](./07-ride-matching-engine/README.md) | Logistics | Java 21, Redis Geo, Kafka, WebSockets | H3 Geospatial Indexing, State Machine |
| [8. Collaborative Engine](./08-collaborative-engine/README.md) | SaaS | Kotlin, Akka/Actors, WebSockets | CRDTs, Eventual Consistency |
| [9. Order Matching Engine](./09-order-matching-engine/README.md) | HFT | Java 21, LMAX Disruptor, Agrona | Microsecond Latency, JIT Tuning |
| [10. Fraud Detection Engine](./10-fraud-detection-engine/README.md) | Security | Java 21, Apache Flink, Neo4j, Drools | Complex Event Processing, Graph Traversal |
| [11. Pure Java KV Store](./11-pure-java-kv-store/README.md) | System / DB | Thuần Java 21, Sockets, Java Concurrency | Boss-Worker NIO, Fine-grained Locking, Background Threads |
| [12. Mini Kafka Broker](./12-mini-kafka-broker/README.md) | Infra / Messaging | Thuần Java 21, NIO, Memory-Mapped Files | Zero-Copy, Sequential I/O, Page Cache, OS Internals |

---

*Lưu ý: Bạn có thể đi vào từng thư mục dự án để đọc file `README.md` (chứa toàn bộ System Design Document chi tiết).*
