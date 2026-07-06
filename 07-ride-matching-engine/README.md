# SDD #7: Cốt Lõi Ghép Cuốc Xe Thời Gian Thực (Real-time Ride Matching Engine)

**Domain:** Logistics / Ride-Hailing (Grab / Uber)
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Java 21 (Data-heavy logic) + Kotlin

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **Matching Engine** cho một ứng dụng gọi xe công nghệ. Đây là trái tim của hệ thống: Khách hàng ấn "Book", hệ thống phải tìm ra tài xế phù hợp nhất (gần nhất, đang rảnh, đánh giá tốt) trong thời gian ngắn nhất, đồng thời theo dõi vị trí của hàng trăm ngàn tài xế gửi lên mỗi vài giây.

Yêu cầu:
- **Location Ingestion:** Nhận và cập nhật tọa độ GPS của 500,000 tài xế online mỗi 5 giây.
- **Matching Algorithm:** Khi có booking, tìm kiếm top K tài xế trong bán kính R. Gửi request đến tài xế 1, nếu từ chối (sau 10s), chuyển sang tài xế 2 (Waterfall Dispatch) hoặc Broadcast cho nhiều tài xế.
- **Driver State Management:** Một tài xế chuyển trạng thái liên tục: Offline -> Online -> In_Transit -> Picked_Up -> Dropped_Off.
- **Dynamic Pricing (Surge):** Dựa vào mật độ tài xế/khách hàng tại một khu vực để tính giá nhân (surge multiplier) theo thời gian thực.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Location Update Throughput**| 100,000 updates/giây (QPS) |
| **Booking Requests** | 5,000 requests/giây peak |
| **Matching Latency** | < 100ms để tìm danh sách ứng viên tài xế |
| **End-to-end P99 (từ lúc Book đến notification Tài xế)** | < 500ms |
| **Data Consistency** | Không bao giờ dispatch 1 cuốc xe cho 2 tài xế cùng lúc |

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 (Virtual Threads) hoặc Kotlin |
| **Geospatial Indexing** | Redis (Geo sets) hoặc custom H3 (Uber's Hexagonal Hierarchical Spatial Index) in-memory |
| **Message Broker** | Apache Kafka (Ingest location & state events) |
| **Real-time Comms** | WebSockets (Ktor hoặc Spring WebSocket) cho driver/rider app |
| **State Store** | Redis (cho ephemeral state) + PostgreSQL/PostGIS (cho persistent tracking) |

---

## 4. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Geospatial Indexing In-Memory ở Scale Lớn

**Bài toán:** Cập nhật vị trí của 500,000 tài xế mỗi 5 giây vào DB truyền thống (kể cả PostGIS) sẽ gây sập. Cập nhật vào Redis GeoSets là cách thông thường, nhưng khi bạn cần matching phức tạp (phải kết hợp vị trí + trạng thái tài xế + loại xe), Redis Geo không hỗ trợ query đa điều kiện tốt.

**Yêu cầu:**
- Implement một **In-Memory Grid/Index sử dụng Uber's H3 library** trong Java. Chia bản đồ thành các ô lục giác (Hexagons).
- Mỗi JVM instance giữ một local state của các tài xế trong khu vực (sharding theo vùng địa lý).
- Cập nhật location = update object in-memory (O(1)).
- Tìm kiếm tài xế = Lấy danh sách tài xế trong H3 cell hiện tại và các cell lân cận k-rings. Lock-free read/write (sử dụng `ConcurrentHashMap` hoặc `ReadWriteLock` tối ưu).

### 🔴 Challenge 2: Distributed State Machine & Concurrency Control (Tránh Double Dispatch)

**Bài toán:** Tài xế A đang được cân nhắc cho chuyến đi X. Cùng lúc đó, thuật toán lại thấy tài xế A cũng phù hợp cho chuyến đi Y. Làm sao đảm bảo tài xế A không nhận 2 request đón khách cùng lúc?

**Yêu cầu:**
- Quản lý trạng thái tài xế như một State Machine phân tán.
- Áp dụng **Optimistic Concurrency Control (CAS - Compare And Swap)** trên Redis hoặc Database.
- Khi Engine quyết định gửi chuyến X cho Tài xế A, nó phải acquire được "lock" hoặc "claim" tài xế. Nếu Tài xế A vừa nhận chuyến khác (version changed), Engine phải thử tài xế B ngay lập tức mà không block thread.
- **Saga Pattern (mini):** Nếu tài xế accept, update state. Nếu timeout, rollback state của tài xế về `AVAILABLE` và dispatch tiếp.

### 🔴 Challenge 3: Real-time Pub/Sub & Connection Management

**Bài toán:** Khách hàng (Rider) cần nhìn thấy xe tài xế di chuyển trên bản đồ. Gửi mọi update vị trí của 500k tài xế qua WebSocket cho tất cả khách hàng là không tưởng.

**Yêu cầu:**
- Thiết kế **Geospatial Pub/Sub**. Khách hàng mở app sẽ subscribe vào "H3 Cell ID" chứa họ và các Cell xung quanh.
- Khi vị trí tài xế được update, backend chỉ đẩy event (broadcast) tới các WebSocket sessions đang subscribe vào Cell đó.
- Handle connection thundering herd khi mạng rớt và hàng trăm ngàn tài xế reconnect cùng lúc.

---

## 5. Lộ Trình Thực Thi

- **Milestone 1:** Ingest Pipeline. Nhận tọa độ qua gRPC/HTTP, lưu vào Redis Geo/H3 in-memory. Kiểm thử với 100k updates/sec.
- **Milestone 2:** Matching Service. Thuật toán tìm kiếm bán kính (Radius Search) kết hợp lọc trạng thái. Implement CAS lock để gán tài xế.
- **Milestone 3:** WebSocket Gateway & Dispatcher. Đẩy thông báo mời cuốc xe cho tài xế, quản lý Timeout (10s không nhận -> pass).
- **Milestone 4:** Surge Pricing Engine. Tính toán Cung (tài xế rảnh) / Cầu (số request) trong từng Cell H3 để nhân giá mỗi phút một lần.
