# BBT Application

Bhaktivedanta Book Trust — Godown & Stall distribution platform for ISKCON.

## Current development status

The Android application is an early local-first prototype.

- Jetpack Compose admin/godown and seller workflows
- Room database for local catalogue (including ISBN/barcode field), stalls, stock, sales, sale-line snapshots, transfers and inventory movements
- Sale stock deduction and sale/movement inserts execute in one Room transaction
- Godown dispatch and stall receipt are separate transactional operations
- Partial receipts are supported and over-receipt is rejected
- Unit tests cover core inventory invariants

**Important:** local Room data is device-only. It is not synchronized to a central server, and demo stock/catalogue is sample data. Authentication, multi-device coordination, backend API, durable sync outbox, production catalogue imports, day-close submission and web management portal are not yet implemented. Do not use this build as the authoritative record for real operations.

## Architecture and roadmap

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for platform architecture, inventory invariants, milestones and production acceptance tests.

## Build & install

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
./gradlew :app:installDebug
```

Requires Android SDK + USB debugging authorized on the device.

All Glories to Śrī Guru and Gaurāṅga.
