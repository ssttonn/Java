# SDD #12: Hệ Thống Nhắn Tin & Phân Phối Sự Kiện (Mini Kafka / Distributed Commit Log)

**Domain:** Infrastructure / Message Broker
**Độ khó:** ★★★★★★ (Extremely Hard)
**Ngôn ngữ chính:** Thuần Java (Không dùng framework)

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Nếu dự án #11 dạy bạn về In-memory Concurrency, thì dự án #12 này sẽ dạy bạn về **High-Performance Disk I/O**. Bạn sẽ clone lại lõi kiến trúc của Apache Kafka: Một hệ thống Distributed Commit Log. 

Bài toán của Message Broker rất khắc nghiệt: Nó phải nhận hàng trăm nghìn message mỗi giây, ghi tất cả vào ổ cứng (Disk) để không bị mất dữ liệu, và đẩy cho Consumer đọc với độ trễ cực thấp. Ghi ra đĩa thường rất chậm, làm sao Kafka có thể nhanh như vậy? Bí mật nằm ở **Sequential I/O, Page Cache, và Zero-Copy**.

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Write Throughput (Producer)**| ≥ 500,000 messages/giây (Ghi xuống đĩa cứng bền vững) |
| **Read Throughput (Consumer)** | ≥ 1,000,000 messages/giây |
| **Data Loss** | RPO = 0 (Không mất message khi crash server) |
| **Memory footprint** | Cực thấp (Dữ liệu hoàn toàn dựa vào OS Page Cache) |

---

## 3. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Memory-Mapped Files (mmap) & Sequential I/O

**Bài toán:** Ghi dữ liệu vào đĩa cứng bằng FileOutputStream truyền thống (Syscall `write()`) rất chậm vì tốn chi phí chuyển đổi User Space <-> Kernel Space. 

**Yêu cầu:**
- Sử dụng `java.nio.MappedByteBuffer` (Memory-Mapped Files). Mmap ánh xạ trực tiếp một file trên ổ cứng vào bộ nhớ RAM của tiến trình. Khi bạn ghi vào byte buffer trên RAM, hệ điều hành (OS) sẽ tự động flush (đồng bộ) xuống đĩa cứng (Page Cache) mà không tốn chi phí Syscall.
- Đảm bảo ghi tuần tự (Append-only log). Ổ cứng HDD/SSD cực kỳ nhanh khi ghi tuần tự (có thể lên tới hàng GB/s), nhưng cực chậm nếu ghi ngẫu nhiên (Random I/O).

### 🔴 Challenge 2: Zero-Copy Network Transfer

**Bài toán:** Khi Consumer yêu cầu đọc 1000 messages từ file log, cách thông thường là: Đọc từ đĩa lên OS Cache -> Copy vào Java Heap -> Copy vào Socket Buffer -> Gửi đi. Có tới 4 lần copy dữ liệu và 2 lần Context Switch. Quá chậm!

**Yêu cầu:**
- Triển khai kỹ thuật **Zero-Copy** sử dụng `java.nio.channels.FileChannel.transferTo()`.
- Lệnh này gọi trực tiếp hàm `sendfile()` của Linux/Unix. Dữ liệu sẽ đi thẳng từ OS Page Cache vào Socket Buffer để truyền qua mạng. KHÔNG CÓ BẤT KỲ byte nào đi vào Java Heap (Zero allocation, Zero GC).

### 🔴 Challenge 3: Topic & Partition Management

**Bài toán:** Xử lý điều phối việc đọc/ghi phân tán.

**Yêu cầu:**
- Chia file log thành các Segments (ví dụ mỗi file 1GB). Khi ghi đầy 1GB, tạo file segment mới.
- Quản lý **Consumer Offset**: Ghi nhớ Consumer A đã đọc tới dòng thứ bao nhiêu trong Log (Lưu offset vào một topic riêng biệt hoặc bộ nhớ).
- Áp dụng Binary Protocol tự định nghĩa cho Producer và Consumer thay vì dùng HTTP (ví dụ: `[Length 4 bytes][Message Bytes]`).

---

## 4. Lộ Trình Thực Thi

- **Milestone 1:** Xây dựng core Commit Log Engine chạy local. Dùng `MappedByteBuffer` để lưu và đọc append-only log.
- **Milestone 2:** Viết TCP Server bằng Java NIO. Implement giao thức nhị phân cho Producer đẩy message.
- **Milestone 3:** Tích hợp Zero-Copy `transferTo()` cho Consumer. Trải nghiệm tốc độ truyền tải chạm ngưỡng băng thông mạng.
- **Milestone 4:** Viết benchmark tool để chứng minh hệ thống của bạn có thể ghi 500k msg/giây xuống đĩa!
