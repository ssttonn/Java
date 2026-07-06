# SDD #10: Hệ Thống Phát Hiện Gian Lận & Rửa Tiền Theo Thời Gian Thực (Real-time Fraud & AML Engine)

**Domain:** Security / Fintech / Banking
**Độ khó:** ★★★★★
**Ngôn ngữ chính:** Java 21 / Kotlin + Apache Flink

---

## 1. Bối Cảnh & Yêu Cầu Nghiệp Vụ

Bạn xây dựng một **Hệ thống Phát Hiện Gian Lận (Fraud Detection Engine)** bảo vệ cổng thanh toán của một ngân hàng hoặc ví điện tử. Mỗi khi người dùng bấm "Chuyển tiền", giao dịch đó phải đi qua hệ thống này. Hệ thống phải đánh giá giao dịch dựa trên hàng trăm luật (rules) nghiệp vụ và mô hình Machine Learning để quyết định: `ALLOW`, `BLOCK`, hoặc `MANUAL_REVIEW`.

Use cases gian lận cần bắt:
- **Velocity Rules (Vận tốc):** "Tài khoản này vừa chuyển 100 giao dịch nhỏ trong 1 phút."
- **Geo-velocity (Dịch chuyển vị trí vô lý):** "Vừa quẹt thẻ ở Hà Nội cách đây 10 phút, giờ lại quẹt thẻ ở Paris."
- **Money Laundering (Rửa tiền - AML):** "Tiền từ Tài khoản A chuyển qua B, C, D rồi gom về E trong vòng 1 ngày" (Graph pattern).

---

## 2. Chỉ Số SLA

| Metric | Target |
|---|---|
| **Evaluation Latency** | < 50ms (Đánh giá xong hàng trăm rules trên 1 giao dịch) |
| **Throughput** | 20,000 TPS |
| **Rule Reload Time** | Không cần khởi động lại hệ thống, luật mới có hiệu lực trong < 2s |
| **Window Analytics** | Có khả năng nhìn lại lịch sử hành vi của user trong 3 tháng |
| **False Positive Rate** | Phải được tinh chỉnh để không block nhầm khách hàng VIP |

---

## 3. Tech Stack Bắt Buộc

| Layer | Technology |
|---|---|
| **Language** | Java 21 hoặc Kotlin |
| **Stream Processing**| Apache Flink (Stateful Processing) hoặc Kafka Streams |
| **Rule Engine** | Drools, EasyRules, hoặc một DSL (Domain Specific Language) tự viết |
| **Feature Store (Cache)**| Redis Cluster (lưu các aggregated metrics thời gian thực) |
| **Graph Database** | Neo4j hoặc TigerGraph (để truy vấn chuỗi rửa tiền) |
| **Message Broker** | Apache Kafka |

---

## 4. Core Challenges (Bài Toán Bắt Buộc)

### 🔴 Challenge 1: Complex Event Processing (CEP) trên luồng dữ liệu vô tận

**Bài toán:** Làm sao để bắt được kịch bản: "Nếu có > 5 giao dịch thất bại do sai mã PIN trong 5 phút, sau đó là 1 giao dịch thành công số tiền lớn, thì khóa tài khoản"? Điều này đòi hỏi phải nhớ trạng thái của các sự kiện rời rạc trên một trục thời gian.

**Yêu cầu:**
- Ứng dụng **Apache Flink CEP** hoặc tự implement stateful windowing trên Kafka Streams.
- Xử lý **Late Events / Out of Order Events**: Giao dịch từ máy POS bị rớt mạng gửi trễ về hệ thống 2 phút, hệ thống vẫn phải ghép đúng vào cửa sổ thời gian (Watermarks mechanism).
- Quản lý State khổng lồ (hàng triệu user đang được theo dõi hành vi) bằng RocksDB embedded trong Flink.

### 🔴 Challenge 2: Dynamic Rule Execution (Thực thi luật động)

**Bài toán:** Đội Risk & Compliance thay đổi luật chống gian lận liên tục. Nếu mỗi lần thêm luật phải sửa code, re-compile và deploy lại toàn bộ Engine thì hệ thống sẽ sập (downtime).

**Yêu cầu:**
- Tích hợp một **Rule Engine** (như Drools) hoặc tự viết một parser phân tích cú pháp biểu thức (ví dụ dùng ANTLR4) để biên dịch một DSL (Domain Specific Language) dạng: `IF user.age < 18 AND tx.amount > 10M THEN BLOCK`.
- Các luật được lưu trong Database. Cứ mỗi 1 phút, một luồng nền (background thread) sẽ pull luật mới về, **compile thành Bytecode hoặc AST (Abstract Syntax Tree)** in-memory, và swap rule set mà không làm gián đoạn các giao dịch đang xử lý.
- Tối ưu hóa: Không phải giao dịch nào cũng chạy qua tất cả các luật. Phân chia luật theo nhóm (Decision Tree Routing).

### 🔴 Challenge 3: Real-time Graph Traversal cho Anti-Money Laundering (AML)

**Bài toán:** Gian lận không chỉ ở 1 tài khoản, mà là mạng lưới tài khoản rác (mules) bơm tiền cho nhau. Bạn cần check xem giao dịch hiện tại có phải là một node trong đồ thị rửa tiền hay không trong thời gian dưới 10ms. Query RDBMS bằng JOIN sâu 5 cấp độ sẽ làm sập DB.

**Yêu cầu:**
- Maintain một bản sao Graph in-memory (hoặc gọi sang Graph Database chuyên dụng được index tốt).
- Thiết kế thuật toán **BFS/DFS giới hạn độ sâu** (depth-bound traversal) trên Graph DB. Ví dụ: Tìm đường đi từ tài khoản gửi tới các tài khoản thuộc danh sách đen (Blacklist) với khoảng cách tối đa 3 hops.
- Cache các Hot Nodes (các tài khoản nhận tiền lớn, ví dụ tài khoản công ty điện nước) để đồ thị không bị phân nhánh quá lớn khi duyệt.

---

## 5. Lộ Trình Thực Thi

- **Milestone 1:** Xây dựng Data Pipeline. Giao dịch đẩy vào Kafka, Flink tiêu thụ, trích xuất Feature (vd: tính tổng tiền tiêu trong ngày) và update vào Redis.
- **Milestone 2:** Viết Rule Engine Service. Giao dịch đi qua Service này, đọc Feature từ Redis, evaluate qua bộ luật tĩnh, trả về kết quả Allow/Block.
- **Milestone 3:** Dynamic Rule Management. Xây dựng CRUD API cho luật, cơ chế hot-reload luật từ DB vào bộ nhớ của Rule Engine (AST Compilation).
- **Milestone 4:** Tích hợp Graph. Push các giao dịch thành công (Edges) vào GraphDB. Đưa luật kiểm tra "Vòng lặp tiền" hoặc "Nhiều hop tới IP rác" vào Rule Engine.
