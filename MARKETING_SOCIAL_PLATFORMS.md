# Marketing social platform connections

## Deployment

Backend and `D:/tkd` must ship together: account requests now use `marketingTeamIds` rather than `marketingTeamId`/`credentialAlias`.

Set `MARKETING_CREDENTIALS_ENCRYPTION_KEY` (`marketing.credentials.encryption-key`) to a Base64-encoded 32-byte cryptographically random key. Store and back it up separately from the database. Losing it makes stored tokens unreadable. This release supports a v1 AES-256-GCM envelope; key rotation requires a separate controlled re-encryption migration.

Set `marketing.providers.facebook.graph-version` to the explicit version approved for the Meta app (the adapters were researched against v27.0). Instagram uses Instagram professional account IDs and Facebook User tokens with Instagram permissions, not the Facebook Page token by default. Facebook uses a Page token, TikTok uses authorized-user token/open_id, and YouTube retains API-key authentication. This feature does not obtain/refresh OAuth credentials.

Flyway V62 adds shared account links, copies the old team, and normalizes connected Facebook `/posts/` IDs. The Java migration V63 reads old `marketing.credentials.<tenant>.<alias>.token` properties and encrypts them in the DB; ensure the old properties are available during this first startup. Missing values are reported by account UUID only and can be entered manually. V64 drops the old columns and adds a unique connected-post identity index. An account without linked teams is admin-only. Flyway runs before scheduler startup; stop old application instances during this coordinated migration. The migration role must own the tables; RLS changes run transactionally and FORCE RLS is restored.

Before migration, check URL aliases that will become the same connected-post identity:

```sql
SELECT c.tenant_id,c.marketing_social_account_id,
 CASE WHEN c.platform='FACEBOOK' AND c.canonical_url LIKE '%/posts/%'
       AND position('_' in c.external_post_id)=0
      THEN a.external_account_id||'_'||c.external_post_id ELSE c.external_post_id END AS resolved_id,
 count(*)
FROM marketing.marketing_content c
JOIN marketing.marketing_social_account a
 ON a.tenant_id=c.tenant_id AND a.marketing_social_account_id=c.marketing_social_account_id
WHERE c.external_post_id IS NOT NULL
GROUP BY 1,2,3 HAVING count(*)>1;
```

Resolve any reported duplicates deliberately before deployment. The migration does not delete or merge historical snapshots/KPI and fails safely if a duplicate remains. Keep a database backup and the old property configuration until the migration has been verified. Rolling the application back also needs the matching schema backup; the removed columns are not backward compatible.

## Behavior and APIs

- `/marketing/social-accounts`: paginated tenant/team-scoped list; response has `marketingTeamIds` and `hasToken`, never token/ciphertext.
- Account create/update: `platform`, `externalAccountId`, `displayName`, `marketingTeamIds`; create optionally accepts `accessToken`. Platform/account ID are immutable. Update uses the dedicated token endpoint.
- `PUT /marketing/social-accounts/{id}/token`: `{accessToken}`; `DELETE` clears it. Both require tenant admin and the existing account-update permission.
- `POST /marketing/social-accounts/{id}/verify`: explicit identity verification, no stored verification flag.
- `POST /marketing/social-accounts/{id}/posts/resolve`: `{canonicalUrl,externalPostId?}`. Returns resolved platform ID, metadata, thumbnail when supplied. No content/KPI is created by resolution.
- Content create accepts `externalPostId?`, but resolves and verifies connected content again before persistence. A primary owner and one selected KPI team are retained. Updating an existing post keeps its identity immutable.
- Instagram shortcode lookup scans at most five 100-item owned-media pages, then requires an explicit API media ID. It never fetches a user URL or follows arbitrary next-page URLs.
- Facebook posts use compound IDs, videos/reels use their object ID. Like count remains likes, not total reactions. Media views/reach differ by platform and API version; optional insights failures leave metrics null while available basic metrics are retained.
- Null is unavailable, not zero. Empty metric sets do not create a snapshot. Official APIs may omit insights depending on media type, token permissions and API version.
- Unlinking a team does not change past attribution or stop existing content sync. New posts require an active linked team. Only admins can reassign the KPI team of an existing post.
- Replacing/removing a token or enabling/disabling a channel invalidates in-flight content versions. Active published posts less than 90 days old are rescheduled; older posts can still be synced manually. Non-retryable credential errors stop polling until corrected.
- Rate limits are enforced both for tenant/platform jobs and actual HTTP requests keyed by credential fingerprint; timeouts, bounded responses and Retry-After apply.

## Verification

Use JDK 21+ and run `mvn -Dtest=Marketing*Test test`. The default JDK on the development host may be Java 17; use the installed JDK 25 for Maven.

For database integration tests, provide an EMPTY disposable loopback PostgreSQL database via `MARKETING_TEST_DATABASE_URL=jdbc:postgresql://localhost:<port>/taeklink_marketing_test_<suffix>`, plus `MARKETING_TEST_DATABASE_USER` and `MARKETING_TEST_DATABASE_PASSWORD`. The test refuses arbitrary database URLs and nonempty databases. The database test is skipped unless explicitly configured.

In `D:/tkd`: `npm run typecheck` and `npm test -- --runTestsByPath src/features/marketing/api/marketing.mapper.test.ts`.

Before production, run migration tests on disposable PostgreSQL, then smoke-test an owned post/video/reel for each configured platform with real credentials and permissions. No real credentials are part of fixtures. Verify the native list/form visually on iOS/Android, including denied permissions, empty lists, pagination, token removal and missing metrics.

## Hibernate collection mapping fix (V65)

The account-to-team collection joins by account UUID only. V65 supplies its required tenant column using `security.current_tenant_id()`. Apply V65 before running the updated backend; existing composite foreign keys and RLS remain intact. This avoids Hibernate 7.2 constructing a synthetic property from a generated ID plus inherited tenant ID, which caused IDs to change on flush. An H2 persistence regression covers insert, repeated flush, commit, reload, token update and team changes with and without initial team links. It does not replace the PostgreSQL RLS integration tests.
