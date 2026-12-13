# KloksKT

Reusable Service Blocks (`Kloks`) for Kotlin / Android in the **ULTRST Armada** ecosystem.

## Responsibilities
- SSE event parser & reconnect backoff (`SseParser`)
- Bearer / Luth authentication session manager (`AuthSessionManager`)
- App update manifest parser & semver checker (`UpdateChecker`)
- Portable `KeyValueStore` contract & in-memory adapter

## Layering
`GutKT` -> `KrnlKT` -> `FrnlKT` -> `KloksKT` -> `FloksKT` -> `SkipoKT`.

## Build & Test
```bash
gradle test --no-daemon
```
