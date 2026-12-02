# BBT Godown & Stall Platform

## Product direction

A single inventory platform for the central godown and approximately 30 field stalls. Android is the operational tool for sellers and godown staff. A web dashboard provides full administration, bulk operations, exports and reporting. Both clients use the same backend API and server-side permissions.

## Architecture decisions

- Android: Kotlin, Jetpack Compose, MVVM, Room for durable local state, WorkManager for retryable sync, Retrofit/kotlin serialization for the API, ML Kit for ISBN barcode scanning.
- Backend: NestJS + TypeScript modular monolith, REST/OpenAPI, PostgreSQL as the authoritative ledger and balance store. Prisma for normal access/migrations; explicit transactions and row locks for stock-changing operations.
- Web: Next.js + TypeScript management dashboard.
- Hosting: AWS EC2 or a managed container service for API, RDS PostgreSQL, S3 for exports/backups, CloudWatch for logs/alarms, Secrets Manager/SSM for secrets. Staging and production must be isolated.
- Avoid microservices, Kafka, Redis and Kubernetes until measured scale requires them.

## Inventory invariants

1. Inventory is counted by book/SKU and location, not by box. Boxes are optional containers used to support physical transfers.
2. Every stock change creates an immutable movement record. Corrections use compensating movements; history is never deleted.
3. A sale must be rejected unless every requested line has sufficient available stock.
4. Dispatch decreases the source location and creates an in-transit quantity. Destination stock increases only when physically received.
5. Partial receipts are supported. The unreceived balance remains in transit; cumulative receipt cannot exceed dispatched quantity.
6. Server-side transactions are authoritative. Client checks are usability checks, not a substitute for server validation.
7. Each offline sale must have a stable UUID/idempotency key and survive app restart before it is considered safely recorded.
8. Multiple offline devices at one stall must sell only from explicitly allocated device stock to prevent offline overselling.

## Core domains

- Identity, roles, user-to-stall assignments and registered devices
- Book catalogue, ISBN/barcodes, languages, categories and effective-dated prices
- Godown receipts / GRNs and supplier references
- Stall locations and box/container references
- Transfers, dispatch lines, receipt lines and discrepancies
- Inventory ledger movements and current balance projections
- Sales, sale lines, payment declarations and returns
- Device allocations and offline outbox/sync conflict records
- Seller shifts, stall day-close declarations and reconciliation
- Audit log, reports and exports

## Development milestones

| Milestone | Status |
|---|---|
| Stabilize local inventory rules and stop prototype overselling | Implemented in foundation branch |
| Room entities, local database, ISBN/barcode field and transactional stock/sale persistence | Implemented in foundation branch; build validation pending |
| API contract and NestJS/PostgreSQL service | Next |
| Authentication, server-side RBAC and registered-device management | Planned |
| GRN, transfers, partial receipt and server ledger | Planned |
| Offline sync outbox and device stock allocations | Planned |
| Next.js management portal and operational reports | Planned |
| Day close, cash/UPI declarations and reconciliation | Planned |
| Pilot one or two stalls, reconcile, then expand | Planned |

## Current prototype boundary

The Android foundation now stores its sample catalogue, stall list, stock, sales, sale-line price/name snapshots, transfers and inventory movements in a local Room database. Sale stock deduction, sale insertion, sale-line insertion and movement insertion run in one Room transaction. Dispatch and receipt are also transactional, and partial receipt is supported.

This is still **device-local sample data**, not a production system. There is no server API, authentication, multi-device synchronization, durable network outbox, device stock allocation, production catalogue import, or real day-close reconciliation. The current role chooser is a demo-only screen. Never use this build as the authoritative record for actual business operations.

## Acceptance tests for the production system

- An offline sale survives force-close and device restart.
- Retrying the same sale UUID never creates a duplicate.
- Two offline devices cannot sell beyond their allocated stock.
- Dispatch reduces source stock; destination stock changes only on receipt.
- Partial receipt (e.g. 98 of 100) leaves 2 in transit.
- A receipt cannot exceed the remaining dispatched quantity.
- A day close is immutable and auditable; corrections are separate adjustments.
- A device returning after multiple days syncs without overwriting newer server state.
