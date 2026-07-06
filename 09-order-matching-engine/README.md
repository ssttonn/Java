# SDD #9: Core Khớp Lệnh Giao Dịch Siêu Tốc (Ultra-Low Latency Order Matching Engine)

**Domain:** Crypto Exchange / High-Frequency Trading (HFT)
**Độ khó:** ★★★★★★ (Extremely Hard)
**Ngôn ngữ chính:** Java 21 (Nghiêm cấm mọi ngôn ngữ có GC pause khó lường)

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng **Order Matching Engine** cho một sàn giao dịch tiền điện tử (Crypto Exchange) hoặc sàn chứng khoán. Đây là thành phần lõi có nhiệm vụ nhận các lệnh Mua (Bid) và Bán (Ask), duy trì Sổ Lệnh (Order Book) và khớp các lệnh trùng giá theo nguyên tắc: Ưu tiên giá (Price-time priority).

Yêu cầu cực đoan:
- **Deterministic (Tính tất định):** Với cùng một chuỗi các lệnh đầu vào, engine luôn phải ra cùng một kết quả trạng thái (State) ở bất kỳ node nào.
- **In-memory Processing:** Mọi thao tác khớp lệnh phải diễn ra hoàn toàn trên RAM. Không bao giờ gọi I/O (Database, Network, File) trên luồng khớp lệnh chính.
- **Auditability:** Mọi thay đổi trạng thái phải được Event Sourced (lưu thành chuỗi sự kiện) để có thể replay lại chính xác lịch sử nếu hệ thống crash.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Matching Throughput** | ≥ 1,000,000 orders/giây (TPS) trên một thread duy nhất |
| **Engine Latency (p99)** | < 10 microseconds (µs) — Cực kỳ khắt khe |
| **GC Pauses** | Không có bất kỳ pause nào > 1ms trên thread lõi |
| **Recovery Time** | < 10 giây (khôi phục lại 10 triệu lệnh từ Event Journal) |

> [!WARNING]
> Chúng ta đang nói về độ trễ tính bằng **Microseconds (µs)**, không phải Milliseconds (ms). Ở cấp độ này, bạn phải tối ưu tới mức Cache Line của CPU (L1/L2/L3 cache), tránh Context Switch hoàn toàn.

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 (Tối ưu hóa ở mức C-like Java) |
| **Concurrency Framework** | **LMAX Disruptor** (Ring Buffer) |
| **Memory Management** | Agrona / Off-heap memory arrays (tránh tạo Object) |
| **Persistence (Journaling)** | Aeron Cluster hoặc custom Memory-Mapped Files (mmap) |
| **API Layer (Ingress/Egress)**| UDP Multicast hoặc TCP Netty bypass kernel (Solarflare) |

---

## 4. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: The LMAX Disruptor Architecture

**Bài toán:** Traditional thread pools và BlockingQueues (dùng lock) quá chậm. Lock gây ra context switch mất vài microsecond. Làm sao để đẩy 1 triệu lệnh Mua/Bán mỗi giây vào Engine để xử lý?

**Yêu cầu:**
- Triển khai kiến trúc **LMAX Disruptor**. 
- Dùng một Ring Buffer khổng lồ (kích thước là lũy thừa của 2, vd: 1048576).
- **Single-Writer Principle:** Chỉ có duy nhất MỘT luồng (Thread) làm nhiệm vụ khớp lệnh. Không dùng bất kỳ cái Lock hay Mutex nào.
- Tránh **False Sharing**: Sử dụng `@Contended` hoặc chèn các biến padding để đảm bảo các Pointers của Ring Buffer nằm trên các CPU Cache Line khác nhau (thường là 64 bytes).

### 🔴 Challenge 2: Data Structure cho L2 Order Book

**Bài toán:** Khi một lệnh Limit Buy giá 50,000 USD được đẩy vào, bạn phải tìm xem có lệnh Ask nào giá <= 50,000 USD không. Nếu có thì khớp, nếu không thì lưu lệnh Buy này vào Order Book. Cấu trúc dữ liệu nào cho phép tra cứu (Find), chèn (Insert), và xóa (Cancel) trong O(1) hoặc O(log N) siêu nhanh?

**Yêu cầu:**
- KHÔNG DÙNG `TreeMap` mặc định của Java vì nó tạo ra Object (Node) cho mỗi entry -> Gây GC overhead.
- Xây dựng Order Book sử dụng **Intrusive Doubly Linked List** kết hợp với một mảng tĩnh (Pre-allocated Array) hoặc **Red-Black Tree custom không tạo object mới**.
- Price Levels phải được tracking nhanh chóng.

### 🔴 Challenge 3: Zero-Allocation & Garbage Collection Elimination

**Bài toán:** Bất kỳ từ khóa `new` nào được gọi trên luồng Matching cũng sẽ tạo rác, khiến GC chạy, gây ra hiện tượng giật lag (Jitter) phá vỡ SLA 10µs.

**Yêu cầu:**
- Sử dụng pattern **Object Pooling** cho Order (lệnh) và Trade (kết quả khớp).
- Mọi dữ liệu (ID, Price, Quantity) nên dùng kiểu `long` nguyên thủy. Cấm dùng `BigDecimal` (thay vì lưu `0.01` USD, lưu `100` cents hoặc dùng fixed-point math).
- Pass Java code qua JVM JIT compiler flags: Disable biased locking, tune C2 compiler, ép thread chạy trên 1 core CPU cụ thể (`Thread Affinity` dùng JNA).

---

## 5. Lộ Trình Thực Thi

- **Milestone 1:** Implement Core L2 Order Book (hoàn toàn In-memory, không API). Viết unit test chứng minh tính đúng đắn của FIFO matching.
- **Milestone 2:** Tích hợp LMAX Disruptor để tạo luồng Ingress (nhận lệnh) -> Matching (khớp) -> Egress (xuất kết quả).
- **Milestone 3:** Tối ưu hóa Object Allocation xuống mức **0 byte/request**. Benchmark bằng JMH (Java Microbenchmark Harness) để đo độ trễ đạt mức µs.
- **Milestone 4:** Viết cơ chế Memory-Mapped Journaling. Ghi mọi lệnh đầu vào ra đĩa với zero-copy để có thể khôi phục Order Book khi server sập.
