# Payment Engine Mentorship Roadmap & Implementation Plan

Chào cậu. Chào mừng đến với team Core Payment. Tôi đã đọc qua SDD của Payment Engine. Đây là một hệ thống Tier-1 cực kỳ quan trọng, SLA p99 < 50ms với 80K TPS và không được phép sai sót dù chỉ 1 đồng. Ở level này, viết code chạy được là chưa đủ, code phải an toàn, dễ bảo trì, có khả năng mở rộng và chịu lỗi tốt.

Với tư cách là Staff Engineer của cậu trong dự án này, tôi sẽ không viết code thay cậu. Tôi sẽ đưa ra design pattern, constraint, và cậu sẽ là người implement. Nếu code không đạt chuẩn Production, tôi sẽ reject thẳng tay. Cậu đã sẵn sàng chưa?

Dưới đây là Roadmap chi tiết chúng ta sẽ đi qua cho **Milestone 1: Foundation & Single-Node Payment Processing**. Tôi đã chia nhỏ nó thành các Task để tuân thủ kiến trúc **Domain-Driven Design (DDD)** kết hợp **Hexagonal Architecture (Ports & Adapters)**.

## User Review Required

> [!WARNING]
> **Cam Kết Bắt Buộc:**
> - Chúng ta sẽ tuân thủ nghiêm ngặt **nguyên tắc 1 chiều của Clean Architecture**: Layer bên ngoài phụ thuộc layer bên trong, Domain Layer tuyệt đối không có dependencies của framework (như Spring hay Database annotations).
> - Mỗi bước tôi sẽ đưa ra yêu cầu. Cậu viết code, submit (gửi lên đây). Tôi sẽ review khắc nghiệt. Pass thì mới đi tiếp.

## Roadmap: Milestone 1 (Foundation)

### Phase 1: Project Skeleton & Architecture Setup
- **Step 1.1: Multi-Module Structure:** Thiết lập Gradle multi-module (`domain`, `application`, `infrastructure`, `presentation`) cho Kotlin/Java 21. 
- **Step 1.2: Base Configurations:** Cấu hình Dependency Injection (Spring/Ktor), cơ chế Error Handling tập trung.

### Phase 2: Core Domain Layer (Trái tim của hệ thống)
- **Step 2.1: Value Objects:** Định nghĩa `Money`, `AccountId`, `TransactionId` (đảm bảo tính bất biến - immutability).
- **Step 2.2: Entities & Aggregates:** Định nghĩa `Wallet` và `LedgerEntry`. Không có JPA annotations ở đây.
- **Step 2.3: Domain Exceptions:** Định nghĩa các lỗi nghiệp vụ (InsufficientBalanceException, AccountLockedException...).
- **Step 2.4: Outbound Ports (Interfaces):** Định nghĩa `WalletRepository`, `LedgerRepository`.

### Phase 3: Application Layer (Use Cases)
- **Step 3.1: Command/Query Models:** Định nghĩa các Data Class cho input/output của Use Case.
- **Step 3.2: Payment Use Case:** Implement logic xử lý giao dịch cơ bản (chưa có lock hay phân tán).
- **Step 3.3: Inbound Ports:** Định nghĩa interfaces cho Use Cases.

### Phase 4: Infrastructure Layer (Adapters)
- **Step 4.1: Database Schema:** Thiết kế migration script (Flyway/Liquibase) với index tối ưu.
- **Step 4.2: Data Access Adapter:** Implement repositories sử dụng Jooq hoặc Spring Data JDBC/R2DBC.
- **Step 4.3: Concurrency Control:** Bắt đầu implement cơ chế Optimistic/Pessimistic Locking đơn giản trên single node.

### Phase 5: Presentation & Testing
- **Step 5.1: API Adapter (REST/gRPC):** Expose endpoints, mapping errors thành standard HTTP/gRPC codes.
- **Step 5.2: Integration Test:** Sử dụng Testcontainers để test happy path & unhappy path.

## Open Questions

1. **Lựa chọn Framework:** Cậu muốn sử dụng Spring Boot 3.3 (với WebFlux/Virtual Threads) hay Ktor 3.x cho hệ thống này? 
2. **Persistence:** R2DBC, Jooq hay pure JDBC (được wrap bằng Virtual Threads)?
3. Cậu đã sẵn sàng để bắt đầu với **Step 1.1: Multi-Module Structure** chưa?

Hãy phản hồi để chốt stack và chúng ta sẽ tiến hành Step đầu tiên!
