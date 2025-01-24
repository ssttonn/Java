# 01-OmniPayX: Global Payment Gateway

**Tagline:** High-performance, highly available payment routing and reconciliation engine.
**Language:** Java 21+
**Cloud:** AWS (Amazon Web Services)
**Architecture Style:** Microservices (Event-Driven)
**System Type:** Production System

## 1. Overview & Outcomes

OmniPayX is a Global Payment Gateway designed to process tens of thousands of transactions per second. The core problem the system solves is ensuring the integrity of financial data (no double-charging) and flexible integration with various payment gateway providers (Stripe, PayPal, domestic) in an environment with variable latency. The system is designed for an organizational scale with multiple specialized technical teams, operating independently by domain.

### Traffic Profile
- **Peak Write Traffic:** 10,000 TPS during holidays (Black Friday, Cyber Monday).
- **Steady Write Traffic:** ~2,000 TPS.
- **R/W Mix:** 20% Read / 80% Write (Primarily creating and updating transaction status).
- **Payload:** Average 2KB - 5KB per payment request (contains cart info, user, encrypted token).
- **Concurrent Sessions:** ~50,000 active connections at the edge.

### Production Posture
The system is a Tier-1 Core System, directly related to the revenue of the entire organization. Any disruption causes severe financial damage. Therefore, OmniPayX requires an extremely high operability mindset: real-time monitoring, automated alerting, rapid failover capabilities, and a 24/7 on-call mechanism. The organization requires services to have clearly defined ownership to minimize the blast radius during incidents.

### Team Ownership

| Team | Mission | Owns services | On-call rotation | Escalation |
|---|---|---|---|---|
| **Payment Gateway Team** | Manages APIs, transaction routing, and Core Payment logic. | `payment-api`, `routing-engine` | 24/7 (Primary) | L3 Engineering Manager |
| **Bank Integration Team** | Manages connections and adapters with external payment partners. | `stripe-connector`, `paypal-connector` | 24/7 (Secondary) | Partner Integration Lead |
| **Risk & Fraud Team** | Risk assessment, blocking anomalous transactions in real-time. | `fraud-checker`, `risk-rules-engine` | Business Hours | Risk Operations |
| **Platform SRE Team** | Manages AWS infrastructure, Kubernetes, CI/CD, Observability. | EKS, MSK, Terraform Modules | 24/7 (Infra) | Head of Platform |

### Learning Outcomes
- **Java 21 Virtual Threads:** Optimizing I/O bound tasks when calling external APIs without incurring OS thread costs.
- **Distributed Transactions:** Handling data consistency using the Outbox Pattern and Idempotency.
- **EKS Ecosystem:** Operating large-scale microservices on Kubernetes.

### Non-Goals
- Not building a UI/Frontend for End-Users (API provision only).
- Not self-storing credit card information (PCI-DSS PAN data) in raw format; the system assumes tokenized data has been received from the client/provider.
- Not building a bulk batch Reconciliation system overnight within the scope of this project (belongs to another project).

---

## 2. Architecture at a Glance

The **Microservices** architecture combined with **Event-Driven** design was chosen to separate the core payment processing logic from the bank integration logic. This approach (compared to a Monolith) allows the Bank Integration Team to deploy new connectors continuously without affecting the uptime of the Payment Gateway. The trade-off is an increase in the complexity of distributed management (tracing, transactions).

### Services Table

| Service | Team | Responsibility | Sync APIs | Async consume/produce | Data owned | Scaling unit | SLO |
|---|---|---|---|---|---|---|---|
| **payment-api** | Gateway Team | Edge service receiving requests, authentication, token resolution, rate limiting. | REST, gRPC | Produce: `payment.created` | Request Log | Pod (CPU) | 99.99% |
| **routing-engine** | Gateway Team | Decides which connector processes based on rules (fees, card type, region). | gRPC | Consume: `payment.created` | Routing Rules | Pod (CPU) | 99.99% |
| **stripe-connector** | Integration Team | Calls Stripe API, handles timeout, retry, idempotency with Stripe. | REST (to Stripe)| Consume: `route.stripe`, Produce: `payment.result`| Stripe Tx Mapping| Pod (Network)| 99.95% |
| **fraud-checker** | Risk Team | Evaluates transaction risk (ML model or rule engine). | gRPC | Consume: `payment.created` | Fraud Scores | Pod (Memory) | 99.9% |

### Components Table

| Component | Type | Responsibility | Dependencies |
|---|---|---|---|
| **Idempotency Filter** | Shared Lib (Java) | Blocks duplicate requests with the same Idempotency-Key within 24h. | Redis |
| **Outbox Relay** | CDC Engine | Reads the outbox table in PostgreSQL and pushes events to Kafka (e.g., Debezium). | PostgreSQL, Kafka |
| **API Gateway** | AWS ALB / Ingress | SSL Termination, WAF, Layer 7 DDoS mitigation mechanism. | AWS WAF |

### Folder Map (DevOps Focus)

```text
01-omnipayx/
├── payment-api/
│   ├── src/main/java/...
│   ├── Dockerfile
│   └── k8s/deployment.yaml
├── routing-engine/
│   ├── src/main/java/...
│   ├── Dockerfile
│   └── k8s/deployment.yaml
├── stripe-connector/
│   ├── src/main/java/...
│   ├── Dockerfile
│   └── k8s/deployment.yaml
├── shared-libs/
│   └── idempotency-starter/
├── docker-compose.yml              # Local Dev deps (Postgres, Redis, Kafka, Zookeeper)
├── docker-compose.override.yml
├── infra/terraform/
│   ├── modules/
│   │   ├── vpc/
│   │   ├── eks/
│   │   ├── rds/
│   │   ├── elasticache/
│   │   └── msk/
│   ├── envs/
│   │   ├── staging/
│   │   └── prod/
├── deploy/
│   └── helm/                       # Helm charts for EKS deployment
└── .github/
    └── workflows/
        ├── ci-payment-api.yml
        ├── ci-routing-engine.yml
        ├── cd-staging.yml
        └── cd-prod.yml
```

### Dependency Rules
- `payment-api` is the edge, only calling downstream via gRPC or pushing events, must not be called upstream.
- Connectors must not communicate with each other.
- All communications recording payment status must go through Kafka (Event-Driven) to ensure no data loss during network disruptions.

---

## 3. System Topology & Scale

### 3.1. C4 / Container Diagram (Services & Stores)

```mermaid
flowchart TD
    user((Merchant / Client))
    stripe[Stripe API]
    iam[Identity Provider]
    
    subgraph OmniPayX Core
        paymentApi[Payment API<br/>Java 21, Spring Boot]
        routingEngine[Routing Engine<br/>Java 21]
        stripeConn[Stripe Connector<br/>Java 21]
        pgCore[(PostgreSQL Core)]
        redisCore[(Redis Idempotency)]
        kafka[(Event Bus / MSK)]
    end
    
    user -->|POST /v1/payments| paymentApi
    paymentApi -->|Validate Token| iam
    paymentApi -->|Check Idempotency| redisCore
    paymentApi -->|Insert Payment & Outbox| pgCore
    paymentApi -->|Publish via Outbox| kafka
    kafka -->|Consume payment.created| routingEngine
    routingEngine -->|Publish route.stripe| kafka
    kafka -->|Consume route.stripe| stripeConn
    stripeConn -->|POST /v1/charges| stripe
    stripeConn -->|Publish payment.result| kafka
    kafka -->|Consume result| paymentApi
```
*Note: The C4 diagram illustrates the communication flows between the client, internal system, and external providers. The databases and event bus act as the connecting backbone.*

### 3.2. Detailed Request Flow (Happy Path)

```mermaid
sequenceDiagram
    participant Client
    participant PaymentAPI
    participant Redis
    participant PostgreSQL
    participant Kafka
    participant RoutingEngine
    participant StripeConnector
    participant StripeAPI

    Client->>PaymentAPI: POST /v1/payments {Idempotency-Key, Amount, Token}
    PaymentAPI->>Redis: SETNX Idempotency-Key
    alt Key exists
        Redis-->>PaymentAPI: 0 (Exists)
        PaymentAPI-->>Client: 200 OK (Cached Response)
    else Key not exists
        Redis-->>PaymentAPI: 1 (Success)
        PaymentAPI->>PostgreSQL: BEGIN TX
        PaymentAPI->>PostgreSQL: INSERT Payment (Status: PENDING)
        PaymentAPI->>PostgreSQL: INSERT OutboxEvent (payment.created)
        PaymentAPI->>PostgreSQL: COMMIT TX
        PaymentAPI-->>Client: 202 Accepted {PaymentId}

        Note over PostgreSQL, Kafka: CDC (Debezium) / Relay polls Outbox
        PostgreSQL-->>Kafka: Publish [payment.created]
        
        Kafka-->>RoutingEngine: Consume [payment.created]
        RoutingEngine->>Kafka: Publish [route.stripe]
        
        Kafka-->>StripeConnector: Consume [route.stripe]
        StripeConnector->>StripeAPI: POST /v1/charges (With Idempotency)
        StripeAPI-->>StripeConnector: 200 OK (Charge ID)
        
        StripeConnector->>Kafka: Publish [payment.result] (Success)
        
        Kafka-->>PaymentAPI: Consume [payment.result]
        PaymentAPI->>PostgreSQL: UPDATE Payment (Status: SUCCESS)
    end
```
*Note: The request flow focuses on asynchronicity. The client receives 202 Accepted immediately once the record is saved to the database. The processing steps with the Bank occur in the background via Kafka and the Outbox pattern.*

### 3.3. Idempotency & Storage Ownership

```mermaid
graph TD
    subgraph Payment Gateway Team
        P[Payment API] -->|Owns| DB1[(Core DB - RDS)]
        P -->|Reads/Writes| R[(Idempotency Cache - Redis)]
    end
    subgraph Integration Team
        S[Stripe Connector] -->|Owns| DB2[(Mapping DB - RDS)]
    end
    subgraph Risk Team
        F[Fraud Checker] -->|Owns| DB3[(Fraud DB - RDS)]
    end
```
*Note: Each domain team owns its own database, avoiding shared database situations that cause bottlenecks and coupling.*

### 3.4. Multi-Region HA & Failover

```mermaid
graph TD
    Client((Client)) --> R53[Route 53 (Latency Based Routing)]
    R53 -->|Region A (us-east-1)| WAF_A[AWS WAF]
    R53 -->|Region B (us-west-2)| WAF_B[AWS WAF]
    
    subgraph Region A (Active)
        WAF_A --> ALB_A[ALB]
        ALB_A --> EKS_A[EKS Cluster A]
        EKS_A --> RDS_A[(RDS Primary)]
    end
    
    subgraph Region B (Active/Standby)
        WAF_B --> ALB_B[ALB]
        ALB_B --> EKS_B[EKS Cluster B]
        EKS_B --> RDS_B[(RDS Read Replica)]
    end
    
    RDS_A -.->|Cross-Region Replication| RDS_B
```
*Note: Active-Standby model for Database, Active-Active for Compute. When Region A goes down, RDS B is Promoted to Primary.*

### 3.5. CI/CD Pipeline Flow

```mermaid
flowchart LR
    Dev([Developer]) -->|Push/PR| GitHub[GitHub Repo]
    subgraph GitHub Actions
        Build[Build (Gradle/Maven)]
        Test[Unit & Contract Tests]
        Scan[Trivy Vuln Scan]
        Image[Docker Build & Push to ECR]
    end
    GitHub --> Build --> Test --> Scan --> Image
    
    Image -->|Update Manifests| ArgoCD[ArgoCD / Helm]
    
    subgraph EKS Staging
        ArgoCD -->|Deploy| Pods_Stg[Staging Pods]
    end
    
    subgraph EKS Prod
        Gate{Manual Prod Gate}
        Pods_Stg -->|Smoke Test OK| Gate
        Gate -->|Approve| Pods_Prod[Prod Pods]
    end
```
*Note: The CI/CD Pipeline uses GitOps with ArgoCD (or direct Helm deploy process via GHA) to ensure the EKS environment is always synchronized with the configuration in Git.*

### 3.6. AWS Compute Deploy Topology (EKS)

```mermaid
graph TD
    subgraph VPC
        ALB[Application Load Balancer]
        RDS[(RDS Multi-AZ)]
        MSK[(MSK Kafka)]
        subgraph EKS Cluster
            IG[Ingress Controller]
            API[Payment API Pods]
            Route[Routing Pods]
        end
    end
    
    ALB --> IG
    IG --> API
    API --> RDS
    API --> MSK
    Route --> MSK
```
*Note: EKS topology. ALB forwards traffic to the Ingress Controller in the EKS cluster. Services communicate internally via Kubernetes Service and call out to RDS/MSK in the same VPC via private subnets.*

### Scale Posture
- **Multi-AZ:** Mandatory for EKS (running nodes across 3 AZs), RDS Multi-AZ, MSK (3 AZ brokers).
- **Multi-Region:** Applied for Disaster Recovery. RDS cross-region replication. RTO (Recovery Time Objective): 15 minutes, RPO (Recovery Point Objective): < 1 minute.

---

## 4. DDD (Domain-Driven Design)

### Bounded Contexts
| Bounded Context | Service | Responsibility |
|---|---|---|
| **Payment Core** | `payment-api` | Manages the payment transaction lifecycle. |
| **Routing** | `routing-engine` | Resolves rules to select the best Gateway/Connector. |
| **Gateway Integration** | `*-connector` | Translates internal standards to the provider's standards. |

### Entities & Aggregates
- **PaymentCore Context:**
  - `Payment` (Aggregate Root): Payment information (ID, amount, currency, status).
  - `Transaction` (Entity): History of status changes (e.g., PENDING -> PROCESSING -> SUCCESS).
- **Integration Context:**
  - `GatewayLog` (Aggregate Root): Original request/response logs from Stripe/PayPal for reconciliation purposes.

### Consistency Strategy
- Accept **Eventual Consistency** between bounded contexts.
- Within the same service (e.g., creating Payment and writing Outbox), use **Strong Consistency** (ACID Transaction on RDS).
- **Idempotency:** Mandatory `Idempotency-Key` Header for all state-changing APIs.

---

## 5. Storage & Data

| Store | Role | Owner | Key/Schema (Conceptual) | Access Pattern | Consistency | Backup/Retention |
|---|---|---|---|---|---|---|
| **RDS (Core)** | Primary DB | `payment-api` | `id, merchant_id, amount, currency, status, idempotency_key, created_at` | R/W by ID. Index on `merchant_id` | Strong (ACID) | Automated Snapshot 30 days. |
| **ElastiCache (Redis)** | Rate Limit, Idemp | `payment-api` | `idemp:{merchant}:{key} -> status` | High-speed KV lookup | Eventual/Strong | N/A (Cache) |
| **RDS (Connector)**| Mapping DB | `stripe-connector`| `internal_payment_id, stripe_charge_id, raw_response, status` | R/W mapping | Strong | 30 days |
| **MSK (Kafka)** | Event Bus | Shared | Topics: `payment.events`, `route.commands` | Sequential R/W | Eventual | 7 days retention |

**Behavior under Peak Traffic:** When traffic spikes, Kafka acts as a giant buffer (Shock Absorber). `payment-api` continues to receive requests and writes to DB+Outbox. Connectors will consume according to their processing capacity (avoiding crashing the Stripe API due to their Rate Limits).

---

## 6. Language Mastery

- **Virtual Threads (Java 21):** Used in API controllers and HTTP Clients calling external APIs. Since calls to banks have high latency (hundreds of ms), Virtual Threads help the system maintain tens of thousands of concurrent connections without exhausting OS threads, minimizing memory footprint.
- **Concurrent Collections:** Using `ConcurrentHashMap` in internal (in-memory) caches for routing rules.
- **ThreadLocal / Scoped Values:** Passing Trace ID and Authentication Context across layers without polluting method signatures, compatible with Virtual Threads.
- **Record Classes:** Used for immutable DTOs (Data Transfer Objects), reducing boilerplate code and preventing accidental data mutation bugs.
- **Switch Expressions & Pattern Matching:** Applied in `routing-engine` to handle complex routing logic branches safely and readably.

---

## 7. API & Events

### API (`payment-api`)
- Protocol: REST (JSON)
- Auth: Bearer Token (JWT)

| Method | Path | Purpose | Auth | Idempotent? |
|---|---|---|---|---|
| POST | `/v1/payments` | Create new transaction | Yes | **Mandatory** (Header: `Idempotency-Key`) |
| GET | `/v1/payments/{id}` | Get transaction status | Yes | Yes |
| POST | `/v1/refunds` | Refund transaction | Yes | **Mandatory** |

### Events (Kafka)
| Topic | Payload Fields (Conceptual) | Producer | Consumers | Ordering |
|---|---|---|---|---|
| `payment.created` | `paymentId, amount, currency, merchantId` | `payment-api` | `routing-engine`, `fraud-checker` | By `merchantId` |
| `route.stripe` | `paymentId, routingData` | `routing-engine` | `stripe-connector` | By `paymentId` |
| `payment.result` | `paymentId, status, providerTxId, errorCode` | `stripe-connector`| `payment-api` | Not required |

---

## 8. Security & Abuse

1. **Threat:** Replay Attacks (Resending the same payment request).
   - **Control:** Idempotency Filter mechanism based on Redis (TTL 24h) + Unique Constraint on DB.
2. **Threat:** DDoS / API Brute-force.
   - **Control:** AWS WAF + Redis Token Bucket Rate Limiting (Limit TPS per Merchant ID).
3. **Threat:** Sensitive information leakage.
   - **Control:** Apply mTLS between microservices. Do not log sensitive fields (like API keys, tokens).
4. **Authn/z:** Merchants use OAuth2 Client Credentials flow to obtain JWT. API Gateway (or Ingress) validates JWT signature, then forwards user context in headers to `payment-api`.

---

## 9. Resilience, SLO & Operability

### Dependency Matrix
| Caller | To (Dep) | Timeout | Retry | Circuit Breaker | Fallback |
|---|---|---|---|---|---|
| `payment-api` | Redis | 50ms | 0 | No | Fail-open (Skip cache, check DB directly) |
| `stripe-connector`| Stripe API | 5s | 2 (Exponential) | Yes (Trip if error > 50%) | Log, change status to FAILED, trigger Alert |
| `payment-api` | Postgres | 200ms | 1 | No | N/A |

- **DLQ (Dead Letter Queue):** If event processing fails more than 3 times, the event is pushed to the `payment.dlq` topic for ops team manual review.
- **SLO / SLI:**
  - **Availability:** 99.99% (Calculated on the ratio of HTTP 5xx returned to clients / total requests).
  - **Latency:** P99 < 500ms for the payment creation endpoint.
- **Alerts:**
  - *Page (24/7 Call):* P99 Latency > 1s lasting for 3 minutes; Error Rate > 1%.
  - *Ticket (Business Hours):* DLQ size > 100 messages.
- **Failure Playbook:** If Stripe API is down -> Change rule in `routing-engine` to route to backup gateway (Braintree).

---

## 10. DevOps — Docker, Compose, IaC, Orchestration, CI/CD

### 10.1. Docker
| Service | Dockerfile path | Base image | Multi-stage | Ports | Healthcheck | User | Build args |
|---|---|---|---|---|---|---|---|
| payment-api | `payment-api/Dockerfile` | `eclipse-temurin:21-jre-alpine` | Yes (JDK builder) | 8080 | `/actuator/health` | `appuser` (1001) | `-Dspring.profiles.active=prod` |
| stripe-connector | `stripe-connector/Dockerfile`| `eclipse-temurin:21-jre-alpine` | Yes | 8080 | `/actuator/health` | `appuser` (1001) | N/A |

- Image tagging: `v<commit-sha>`, using Trivy to scan vulnerabilities in CI.

### 10.2. Docker Compose (Local Dev)
- Purpose: Provides an independent local dev environment for developers. Not used in place of staging/prod.
- `docker-compose.yml` structure:
  - `postgres` (Image: postgres:15)
  - `redis` (Image: redis:7-alpine)
  - `zookeeper` & `kafka` (Image: bitnami/kafka)
  - `wiremock` (Mock API for Stripe)
- Verification command: `docker compose up -d` -> `curl http://localhost:8080/actuator/health`.

### 10.3. Terraform / IaC (AWS)
- **Remote state:** Stored on S3 bucket `omnipayx-tf-state`, locked by DynamoDB.
- **Module Catalog:**
  | Module | Main Resources | Env | Used by |
  |---|---|---|---|
  | `vpc` | VPC, Public/Private Subnets, NAT, IGW, Route tables | All | Shared Infra |
  | `eks` | EKS Cluster, Node Groups (M6i), OIDC, IAM Roles | All | Compute |
  | `rds` | RDS Postgres Multi-AZ, Parameter Groups | Prod | `payment-api` |
  | `msk` | MSK Cluster, Security Groups | Prod | All |

- Env layout: Env variables are separated into `envs/staging/terraform.tfvars` and `envs/prod/terraform.tfvars`.

### 10.4. AWS Compute: EKS (Kubernetes)
- **ADR (Architectural Decision Record): Why choose EKS instead of ECS?**
  The Payment Gateway system requires complex resource management capabilities and good isolation (namespaces) between the Gateway Team and Integration Team. The Kubernetes ecosystem provides powerful tools like Helm (release management), KEDA (auto-scaling based on Kafka queue length), and advanced Ingress Controllers (DDoS mitigation, WAF) which align with the system's Tier-1 requirements. Although EKS is more complex than ECS, for a "multi-team" scale, EKS is a better long-term choice.
- Deploy artifact: Helm charts stored in the `deploy/helm/` directory.
- Autoscaling: HPA (Horizontal Pod Autoscaler) based on CPU utilization (target 70%).

### 10.5. CI/CD Pipeline (GitHub Actions)
- **Pipeline Flow:** PR Commit -> Build (Gradle) -> Unit/Integration Tests (Testcontainers) -> SonarQube Scan -> Trivy Image Scan -> Push ECR.
- **Stages:**
  | Stage | Jobs | Gates | Artifacts |
  |---|---|---|---|
  | **CI** | Build, Test, Scan | Unit Test Pass, Vulnerability < High | Docker Image (ECR) |
  | **CD (Staging)** | Helm upgrade | CI Pass | Deploy to EKS Staging |
  | **CD (Prod)** | Helm upgrade | **Manual Approval** from QA/Tech Lead | Deploy to EKS Prod |
- Rollback: `helm rollback <release-name> <revision>`.

### 10.6. Config & Secrets
- **Secrets Management:** Utilizing AWS Secrets Manager integrated with EKS via External Secrets Operator (or IRSA). Absolutely **do not** embed API keys, DB passwords into environment variables in the code repo.
- **Network:** EKS Nodes and RDS reside in Private Subnets, only allowing traffic from ALB in Public Subnets.

### 10.7. Observability
- OpenTelemetry (OTel) Java Agent is embedded into the container to automatically capture Traces and Metrics.
- Data is shipped to Prometheus (Metrics) and Jaeger/X-Ray (Traces).

---

## 11. Acceptance Criteria / DoD (Definition of Done)
- [x] Code coverage > 80%.
- [x] Testcontainers integration for database and Kafka in unit tests.
- [x] `docker compose up` runs successfully locally, with Stripe mock.
- [x] Terraform plan on `staging` reports no errors, modules link correctly to VPC.
- [x] CI pipeline successfully pushes image to ECR.
- [x] Secrets (Stripe API Key) successfully read from AWS Secrets Manager, no hardcoding.
- [x] Failover test: kill local Redis, system bypasses cache without crashing.

## 12. Appendix
- **ADR 01:** Chose EKS for multi-team governance capabilities and tooling ecosystem.
- **ADR 02:** Chose Outbox Pattern instead of 2PC (Two-Phase Commit) to avoid distributed bottlenecks and ensure safe event publishing.
- **Inventory Paths:**
  - Dockerfiles: `payment-api/Dockerfile`, `stripe-connector/Dockerfile`
  - IaC: `infra/terraform/`
  - Helm: `deploy/helm/`
  - CI: `.github/workflows/`
