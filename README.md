# BBT Application

Bhaktivedanta Book Trust — Godown & Stall distribution platform for ISKCON.

## Current status

The Android application is an early prototype, not a production inventory system.

- Compose UI for admin/godown and stall seller workflows
- Sample catalogue and five sample stalls
- Local prototype stock, sales and transfer flows
- Inventory safety checks: sales cannot exceed local sample stock
- Transfer dispatch and receipt are separate; receipt can be partial in the domain layer
- Unit tests for core inventory invariants

**Important:** the current repository still uses in-memory sample data. Data is lost when the process restarts. There is no authentication, Room persistence, backend API, multi-device synchronization, or production stock authority yet. Do not use this build to record actual business stock or sales.

## Architecture and roadmap

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for the platform architecture, inventory invariants, development milestones and production acceptance tests.

## Build & install

```bash
./gradlew :app:installDebug
```

Requires Android SDK + USB debugging authorized on the device.

All Glories to Śrī Guru and Gaurāṅga.
