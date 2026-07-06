# SDD #11: Động Cơ Lưu Trữ Key-Value Đa Luồng (Pure Java In-Memory KV Store)

**Domain:** Database Internals / System Programming
**Độ khó:** ★★★★☆
**Ngôn ngữ chính:** Thuần Java (Pure Java) - Không sử dụng bất kỳ Framework nào (Không Spring, Không Netty)

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Để thực sự "master" về **Java Thread, Concurrency, và Synchronization**, cách tốt nhất là tự tay code một Database. Bạn sẽ xây dựng một **Mini Redis** (In-Memory Key-Value Store) hoàn toàn bằng Java thuần (Core Java).

Dự án này sẽ ép bạn phải đối mặt trực tiếp với các vấn đề kinh điển của hệ điều hành và lập trình đa luồng: Race conditions, Deadlocks, Thread pool management, Context switching, và Memory visibility.

Yêu cầu nghiệp vụ:
- **Server:** Chạy một custom TCP server lắng nghe kết nối từ các client.
- **Protocol:** Tự parse giao thức RESP (REdis Serialization Protocol) dạng văn bản qua socket.
- **Data Structures:** Hỗ trợ lưu trữ String, List, và Set.
- **Concurrency:** Xử lý hàng nghìn kết nối đồng thời. Hỗ trợ đọc/ghi đồng thời trên cùng một cấu trúc dữ liệu mà không bị hỏng dữ liệu.
- **Background Tasks:** Xóa các key hết hạn (TTL) bằng background threads, và định kỳ lưu snapshot dữ liệu xuống đĩa (RDB style).

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Max Concurrent Connections** | ≥ 10,000 kết nối TCP đồng thời |
| **Throughput** | ≥ 150,000 requests/s trên máy tính cá nhân |
| **Thread Safety** | 100% (Không bao giờ có lỗi Data Race hoặc ConcurrentModificationException) |
| **Memory Overhead** | Không sử dụng các khóa (locks) cồng kềnh trên toàn bộ database (Global lock). |

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Thuần Java 21 |
| **Network I/O** | `java.net.ServerSocket` (Blocking I/O) hoặc `java.nio` (NIO Selectors) |
| **Concurrency Core** | `java.lang.Thread`, `Runnable`, `Callable` |
| **Thread Pools** | `java.util.concurrent.ExecutorService`, `ThreadPoolExecutor` |
| **Synchronization** | `synchronized`, `wait()`, `notifyAll()`, `ReentrantLock`, `ReadWriteLock`, `StampedLock` |
| **Atomic & Lock-free** | `java.util.concurrent.atomic.*` (AtomicInteger, AtomicReference) |
| **Data Structures** | `ConcurrentHashMap`, `ConcurrentLinkedQueue`, `CopyOnWriteArrayList` |

---

## 4. Core Challenges (Bài Toán Phải Dùng Thread Để Giải Quyết)

### 🔴 Challenge 1: Connection Handling & Thread Pool Design

**Bài toán:** Bạn dùng `ServerSocket.accept()` để nhận kết nối TCP. Nếu mỗi kết nối tạo một `new Thread()`, với 10,000 kết nối server sẽ sập vì tràn bộ nhớ (Mỗi platform thread tốn ~1MB stack size) và chi phí context switch quá lớn.

**Yêu cầu:**
- Tự thiết kế một hệ thống quản lý luồng (Worker Pool) thay vì dùng 1 thread / 1 connection.
- **Cách 1 (Classic NIO):** Dùng 1 Thread (Boss) chạy `Selector` để hứng event I/O, và đẩy request vào một `BlockingQueue`. Một Thread Pool cố định (Worker Threads) sẽ lấy request từ Queue ra xử lý.
- **Cách 2 (Modern Java 21):** Thử nghiệm với **Virtual Threads (JEP 444)**: Cho phép dùng mô hình 1 thread / 1 connection nhưng bằng Virtual Thread. Bạn sẽ benchmark xem Virtual Threads đánh bại Thread Pool truyền thống như thế nào về độ dễ code và hiệu năng.

### 🔴 Challenge 3: Fine-grained Locking (Khóa hạt mịn) thay vì Global Lock

**Bài toán:** Khi nhiều Client gửi lệnh `SET` và `GET` cùng lúc, database in-memory có thể bị race condition. Nếu bạn bọc toàn bộ Database bằng từ khóa `synchronized`, hệ thống sẽ an toàn nhưng chỉ xử lý được 1 request tại 1 thời điểm (thắt cổ chai).

**Yêu cầu:**
- Áp dụng **Fine-grained locking**: Chỉ lock ở mức độ một "Bucket" trong Hash Map, hoặc ở mức độ từng Key.
- Sử dụng `ReentrantReadWriteLock` cho các thao tác phức tạp (Nhiều luồng có thể cùng `GET` một key cùng lúc mà không block nhau, nhưng khi có luồng `SET` thì phải block tất cả).
- Nâng cấp lên `StampedLock` (Java 8+) để thử nghiệm cơ chế Optimistic Read (Đọc lạc quan không dùng khóa, sau đó validate xem dữ liệu có bị ghi đè trong lúc đọc không).

### 🔴 Challenge 3: Thread Interruption & Background Eviction (TTL)

**Bài toán:** Lệnh `SET key value EX 10` yêu cầu key tự động biến mất sau 10 giây. Làm sao để phát hiện và xóa nó?

**Yêu cầu:**
- Thiết kế một **Daemon Thread (Background Thread)** làm nhiệm vụ Eviction.
- Thread này phải liên tục ngủ (sleep), và định kỳ thức dậy (wake up) quét qua các key có TTL để xóa. Phải sử dụng cơ chế `wait()` và `notify()` hoặc `Condition variables` để điều khiển luồng này ngủ an toàn, không tốn CPU.
- Xử lý **Thread Interruption**: Khi server được lệnh Shutdown (`SIGTERM`), làm sao để dừng an toàn các background threads đang chạy dở dang? Xử lý đúng ngoại lệ `InterruptedException`.

### 🔴 Challenge 4: Đọc/Ghi File Đa Luồng (Persistence Snapshot)

**Bài toán:** Định kỳ 5 phút, một thread sẽ tạo Snapshot toàn bộ dữ liệu ra file (RDB). Trong lúc đang ghi ra file, hàng ngàn threads khác vẫn đang sửa dữ liệu. Làm sao file Snapshot không bị hỏng (chứa 1 nửa dữ liệu cũ, 1 nửa dữ liệu mới)?

**Yêu cầu:**
- Triển khai thuật toán Copy-on-Write hoặc tận dụng tính chất của `ConcurrentHashMap.iterator()`.
- (Nâng cao) Phân chia I/O ra một thread riêng chuyên biệt để không làm chậm luồng xử lý chính.

---

## 5. Lộ Trình Thực Thi Để Master Java Thread

- **Milestone 1:** Viết TCP Server dùng `ServerSocket` chặn (Blocking I/O). Tự code một custom `ThreadPool` bằng tay với `Queue` và `wait/notify` thay vì dùng thư viện có sẵn để hiểu bản chất luồng.
- **Milestone 2:** Thay thế hệ thống mạng bằng Java NIO (`Selector`, `SocketChannel`). Quản lý Non-blocking I/O đa luồng. Cấu trúc lại thành mô hình Reactor (Boss-Worker).
- **Milestone 3:** Triển khai các Data Structure (String, List, Set) với cơ chế Lock an toàn (ReadWriteLock, StampedLock, CAS). Đảm bảo Thread-safety 100%.
- **Milestone 4:** Viết Background Threads cho TTL và Snapshot. Xử lý Shutdown Hook để dọn dẹp Threads an toàn. Viết Script bắn 150k TPS vào server để stress test.
