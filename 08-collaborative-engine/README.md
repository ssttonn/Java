# SDD #8: Nền Tảng Chỉnh Sửa Tài Liệu Đồng Thời (Real-time Collaborative Engine)

**Domain:** SaaS / Productivity (Giống Google Docs, Figma, Notion)
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Kotlin / Java 21

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng backend cho một trình soạn thảo văn bản nơi nhiều người dùng có thể cùng gõ trên một tài liệu cùng lúc. Mọi thao tác (thêm chữ, xóa chữ, bôi đậm) của người này phải hiện lên màn hình người kia gần như tức thì, mà không bị xung đột (conflict), ghi đè (overwrite) hay mất dữ liệu, ngay cả khi mạng bị lag.

Yêu cầu:
- **Real-time Sync:** Đồng bộ vị trí con trỏ (cursors) và nội dung gõ theo thời gian thực.
- **Offline Support & Reconnection:** Người dùng rớt mạng, gõ offline 5 phút, khi có mạng lại, hệ thống phải merge (hợp nhất) thay đổi của họ với người khác một cách mượt mà.
- **Document History & Snapshots:** Lưu trữ lịch sử chỉnh sửa (undo/redo ở mức độ collaboration) và tạo snapshot định kỳ để tải nhanh.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Max Concurrent Users per Doc** | 100 users gõ cùng lúc trên 1 tài liệu |
| **Max Active Documents** | 100,000 tài liệu đang được mở chỉnh sửa |
| **Keystroke Sync Latency** | < 50ms (Server processing time) |
| **Data Integrity** | Mọi client cuối cùng phải nhìn thấy cùng một nội dung (Eventual Consistency) |
| **Memory usage per Doc** | Cực thấp (nếu không 100k docs in-memory sẽ sập) |

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Kotlin (Coroutines Channels cho message routing) |
| **Concurrency Model** | Actor Model (Akka) HOẶC Kotlin Coroutines Actors (mỗi Document là một Actor) |
| **Algorithm** | CRDTs (Conflict-free Replicated Data Types) như Yjs/Automerge HOẶC OT (Operational Transformation) |
| **Communication** | WebSockets |
| **Storage** | MongoDB/PostgreSQL (cho snapshots) + Redis/Kafka (cho event log pub/sub) |

---

## 4. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Giải Quyết Xung Đột bằng CRDTs (hoặc OT) tại Backend

**Bài toán:** User A và User B cùng sửa từ "Mèo" thành "Con Mèo" và "Mèo Con" cùng một phần nghìn giây. Hệ thống phải quyết định nội dung cuối cùng là gì mà tất cả các client đều đồng thuận.

**Yêu cầu:**
- Thay vì dùng khóa (locking - làm chậm) hoặc Last-Write-Wins (gây mất dữ liệu), bạn phải implement cấu trúc dữ liệu **CRDT (LWW-Element-Set hoặc Sequence CRDT như RGA)** trên Backend.
- (Tùy chọn) Hoặc tích hợp thư viện Y-CRDT (Rust compiled sang JNI/WASM) vào JVM để xử lý việc merge state.
- Backend phải duy trì state của Document in-memory. Khi nhận một "delta" (thay đổi) từ client, backend apply delta vào state, sau đó broadcast delta cho các client khác.

### 🔴 Challenge 2: Stateful Routing & Actor Model

**Bài toán:** WebSockets kết nối người dùng vào nhiều node server khác nhau. Nhưng để đồng bộ một Document, tất cả thay đổi của tài liệu đó phải được serialize (xử lý tuần tự) để đảm bảo tính toàn vẹn.

**Yêu cầu:**
- Thiết kế hệ thống **Sticky Routing** hoặc sử dụng **Actor Model**.
- **Mỗi Document là một Actor**. Mọi thay đổi gửi đến Document X, bất kể từ node WebSocket nào, đều phải được route (chuyển tiếp qua Kafka hoặc gRPC) về đúng **Node đang chứa Actor của Document X**.
- Xử lý Rebalancing: Nếu Node chứa Document X bị crash, một Node khác phải khởi tạo lại Actor cho Document X từ database snapshot và Kafka event log trong chưa tới 1 giây, các WebSockets clients phải tự động reconnect.

### 🔴 Challenge 3: Memory Management & Snapshotting

**Bài toán:** CRDT lưu trữ lịch sử mọi thao tác (tombstones cho dữ liệu bị xóa) khiến kích thước bộ nhớ phình to vô hạn theo thời gian (Metadata overhead).

**Yêu cầu:**
- Implement thuật toán **Garbage Collection cho CRDT**: Xóa các tombstones an toàn khi xác nhận 100% clients đã đồng bộ qua mốc thời gian đó.
- **Periodic Snapshotting**: Cứ mỗi 100 thao tác, lưu state hiện tại xuống Database. Khi một client mới mở tài liệu, thay vì gửi hàng triệu operations từ đầu, tải Snapshot mới nhất + các operations nhỏ lẻ phát sinh sau đó.

---

## 5. Lộ Trình Thực Thi

- **Milestone 1:** Xây dựng WebSocket Server với Kotlin Ktor. Quản lý Connection sessions, broadcast message thô.
- **Milestone 2:** Tích hợp thuật toán CRDT. Xây dựng logic apply diff/delta và giải quyết xung đột in-memory cho 1 node duy nhất.
- **Milestone 3:** Chuyển đổi sang kiến trúc Distributed. Phân tán các Document Actors ra nhiều JVM instances. Dùng Kafka làm Pub/Sub backbone để các node nói chuyện với nhau.
- **Milestone 4:** Lưu trữ và Phục hồi. Cài đặt hệ thống Snapshot xuống PostgreSQL/MongoDB. Benchmark test với hàng ngàn fake clients bắn WebSocket messages liên tục.
