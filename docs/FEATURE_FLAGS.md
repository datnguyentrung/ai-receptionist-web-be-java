# Activity feature flags

## Contracts and ownership

The global snapshot lives in security.activity_feature_flag. V49 adds one locked revision row; flags without a row remain enabled. PlatformOwnerService still authorizes writes. Neither flag data nor its cache replaces tenant authorization or RBAC.

- GET /api/v1/activity-features: unchanged public legacy map.
- GET /api/v1/activity-features/snapshot: authenticated full snapshot, string version, ETag/If-None-Match support (304).
- GET /api/v1/activity-features/events: authenticated SSE; feature-flags events carry complete snapshots. JWT expiry or five minutes ends the stream.
- PUT /api/v1/activity-features/{id}: unchanged request and owner check; now returns the committed snapshot.
- FEATURE_DISABLED remains HTTP 403. Feature state unavailable at the HTTP filter returns HTTP 503 with FEATURE_STATE_UNAVAILABLE.

The snapshot includes GLOBAL scope, version, updatedAt, features, verifiedAt (last database read), and serverTime (serialization time). Mobile normalizes the remaining 60-second freshness lease to its local clock. Server and client clocks need not match. Persistent mobile snapshots contain local verification time, never credentials or permission data.

## Data flow and recovery

PostgreSQL -> global snapshot module -> Redis cache / Redis Pub/Sub -> each instance's SSE connections -> mobile Query cache -> SQLite native adapter.

Redis key: activity-feature-flags:global:snapshot. Lock: same key plus :lock. Pub/Sub channel: activity-feature-flags:global:events. Cache TTL never exceeds 60 seconds from verification; lock TTL is ten seconds. Cache-fill ownership and version ordering are checked atomically. Cache misses serialize locally and use a distributed fill lock; an unavailable Redis falls back to bounded PostgreSQL access. No L1 cache is introduced.

The revision row is locked while reading/updating flags. No-op updates do not increment version or publish. Publish occurs after transaction commit. Reconciliation runs every 30 seconds and reloads PostgreSQL, repairs cache and sends complete snapshots. Each connected instance also sends a snapshot heartbeat every 20 seconds; it never extends freshness without database verification. Duplicate and older versions cannot roll mobile state back. A lost publisher is repaired by reconciliation or TTL. No durable replay/outbox guarantee is offered.

One mobile runtime owns hydration, stream, fallback snapshot requests, expiry timers and retries. The Query cache is the only in-memory feature state. Read hooks are disabled queries with selectors and issue no requests. Activities reads synchronously; route gates subscribe. Expired/unknown state is blocked with explicit retry, distinct from disabled. Active features disabled remotely redirect once to Activities. Network and AppState events abort work and reconnect with jittered exponential backoff. An SSE 401 uses the normal HTTP snapshot path to invoke the existing refresh-token machinery. A generation and session check rejects late responses after logout or context changes.

SQLite uses the existing database, migration journal and a single-row global snapshot table. Writes are serialized, atomic and version-conditional. Web keeps snapshots in RAM and never imports the native database adapter. expo-network is the only added dependency, required because no native connectivity adapter existed. Rebuild the native development/application binary after installing it.

## Sequence diagrams

### Startup and reconnect

~~~mermaid
sequenceDiagram
 participant App
 participant SQLite
 participant Query
 participant Backend
 App->>SQLite: Hydrate compatible fresh snapshot
 SQLite-->>Query: Cached global flags
 App->>Backend: Open authenticated SSE
 Backend->>Backend: Register connection before reading snapshot
 Backend-->>Query: Complete versioned snapshot
 Query->>SQLite: Persist accepted version
 Note over App,Backend: Reconnect repeats registration + current snapshot; no replay assumed
~~~

### Navigation and backend guard

~~~mermaid
sequenceDiagram
 participant User
 participant Activities
 participant Gate
 participant Query
 participant Guard
 participant Redis
 User->>Activities: Press feature
 Activities->>Query: Read RAM
 Activities->>Gate: Navigate when enabled
 Gate->>Query: Subscribe; no network request
 User->>Guard: Business request
 Guard->>Redis: Read global snapshot
 Note over Guard,Redis: PostgreSQL only on miss/outage; RBAC remains independent
~~~

### Admin update

~~~mermaid
sequenceDiagram
 participant Admin
 participant Backend
 participant PostgreSQL
 participant Redis
 participant Mobile
 Admin->>Backend: PUT feature (platform owner)
 Backend->>PostgreSQL: Lock revision, change flag, increment version
 PostgreSQL-->>Backend: Commit
 Backend->>Redis: Version-conditional cache write + publish
 Redis-->>Backend: Pub/Sub on each instance
 Backend-->>Mobile: Complete SSE snapshot
 Note over Backend,Redis: Reconciliation/TTL repair missed publication
~~~

## Deploy and validate

1. Deploy backend plus Flyway V49 before mobile. Keep legacy map endpoint and existing feature IDs. No tenant flag overrides are introduced.
2. Allow streaming at the proxy: disable response buffering and compression buffering, permit Bearer Authorization, and use read timeouts above 20 seconds (recommend 90 seconds). Honor X-Accel-Buffering: no. Preserve application CORS allowlist.
3. Deploy mobile after installing dependencies/rebuilding native binaries. Test Android and iOS foreground/background, airplane mode, reconnect, logout, tenant switch and token expiry.
4. Standard backend test command: .\mvnw.cmd test. Focused fallback when unrelated tests do not compile: .\scripts\test-feature-flags.ps1. This compiles only the explicitly listed tests and does not repair unrelated tests.
5. Mobile: npm run typecheck; npm test -- --watch=false src/features/activities src/features/check-in/services/faceCheckInEventStream.test.ts.
6. Real integration test is opt-in: set FEATURE_FLAG_TEST_JDBC_URL, FEATURE_FLAG_TEST_DB_USER, FEATURE_FLAG_TEST_DB_PASSWORD and optionally FEATURE_FLAG_TEST_REDIS_HOST/PORT, then run the focused script. Use a disposable EMPTY database and dedicated Redis; the test creates the feature tables and intentionally fails if they already exist. It does not drop or truncate tables.
7. Load test: set FEATURE_FLAG_BASE_URL including /api/v1 and FEATURE_FLAG_TOKENS_FILE pointing to an untracked JSON array of valid tokens, then run node scripts/load-feature-flags.mjs 100. Repeat for 1000, 5000 and 10000 only in a designated environment. Supply enough distinct users because the backend permits three connections per user. The script does not mutate flags. Run admin updates manually to observe propagation.

Metrics: activity.features.cache.hit, cache.miss, redis.fallback, database.snapshot, cache.write.failure, publish.failure, reconcile.failure, sse.connections and sse.queue (all under activity.features). Read actuator metrics through the deployment's existing authorized observability configuration. Compare database.snapshot before/after repeated warmed protected requests: no increase is expected except scheduled reconciliation. Use independent CPU/memory/PostgreSQL/Redis monitoring alongside the load script. The script's transport latency is not commit-to-render latency.

## Changes and verification limits

Backend: extended existing flag module/controller/filter; added snapshot and stream modules, V49, focused tests, opt-in integration test and load/test scripts. Existing ActivityFeatureAccess and websocket callers are retained.

Mobile: replaced flag polling/mutation handling, changed Activities and FeatureAccessGate to cache reads, added runtime/domain/persistence modules and Drizzle 0001; extracted the existing SSE frame parser into infrastructure while preserving its check-in re-export. AppProviders owns runtime mounting. The authentication facade exposes its existing store for session-aware runtime consumption.

Removed behavior: per-click feature fetch, per-route feature fetch, both 15-second flag pollers, and unversioned local flag mutation writes. No unrelated user changes were reverted.

Observed verification and environment limitations are reported in the implementation handoff. Real PostgreSQL/Redis, device E2E and load measurements must be run against configured environments before claiming production capacity. Pub/Sub is not durable, and total PostgreSQL/Redis outages intentionally block unknown state. Network latency and server scheduling affect observed propagation; the 60-second policy is a freshness lease, not instantaneous revocation.

## Verification in this implementation

- Backend production compile passed. Focused tests: 10 passed; real PostgreSQL/Redis integration test skipped because FEATURE_FLAG_TEST_JDBC_URL was not configured.
- Mobile typecheck passed. Seven relevant Jest suites passed (37 tests), including existing check-in SSE behavior.
- The standard backend test lifecycle currently fails during test compilation in the existing MarketingTargetServiceTest because its constructor invocation does not match MarketingTargetService. That unrelated code was preserved; the focused script bypasses only unrelated test compilation.
- Native device E2E and real load levels were not executed: no designated device/backend load environment or integration database credentials were supplied. No capacity numbers are claimed.
- Expo web production export passed (8,288 modules), output in the ignored .expo/feature-flags-web-check directory.
