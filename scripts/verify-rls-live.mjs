import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import crypto from 'node:crypto';

const BASE = 'http://127.0.0.1:18085';
const PSQL = process.env.PSQL_BIN || 'D:\\TKD_Van_Quan\\ai-receptionist-web-be-java\\target\\pg17\\bin\\psql.exe';
const data = JSON.parse(readFileSync('target/phase5-local.json', 'utf8'));

function assert(cond, msg) {
  if (!cond) throw new Error('ASSERTION FAILED: ' + msg);
  console.log('PASS:', msg);
}

function psqlQuery(user, sql) {
  return execFileSync(
    PSQL,
    ['-h', '127.0.0.1', '-p', '55436', '-U', user, '-d', 'taeklink_v7_test_phase5', '-t', '-A', '-c', sql],
    { encoding: 'utf8', env: { ...process.env, PGPASSWORD: process.env.PGPASSWORD || 'phase5' } }
  ).trim();
}

async function api(path, { method = 'GET', token, body } = {}) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetch(`${BASE}${path}`, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
  });
  const text = await res.text();
  let json = null;
  try { json = text ? JSON.parse(text) : null; } catch {}
  return { status: res.status, json, text };
}

// 1. Verify DB role NOBYPASSRLS and absence of phase5_preauth_null_tenant
const bypass = psqlQuery('postgres', "SELECT rolbypassrls FROM pg_roles WHERE rolname = 'phase5_app';");
assert(bypass === 'f', 'phase5_app has rolbypassrls = false');

const legacyPolicies = psqlQuery('postgres', "SELECT count(*) FROM pg_policies WHERE policyname = 'phase5_preauth_null_tenant';");
assert(legacyPolicies === '0', 'phase5_preauth_null_tenant policy is completely absent');

// 2. Verify fail-closed RLS as phase5_app with empty session context
const failClosed = psqlQuery('phase5_app', `
  SELECT (SELECT count(*) FROM core.tenant_membership)
       + (SELECT count(*) FROM security.auth_session)
       + (SELECT count(*) FROM security.role)
       + (SELECT count(*) FROM security.role_permission)
       + (SELECT count(*) FROM security.user_role)
       + (SELECT count(*) FROM game.game_v7_profile);
`);
assert(failClosed === '0', 'phase5_app with unset tenant/preauth context sees 0 rows across all 6 protected tables');

// 3. Verify live HTTP auth: student & coach login
const stuLogin = await api('/api/v1/auth/mobile/login', {
  method: 'POST',
  body: { phoneNumber: data.student, password: data.password, idDevice: 'rls-stu-1', platform: 'ANDROID' },
});
assert(stuLogin.status === 200 && stuLogin.json?.accessToken && stuLogin.json?.refreshToken, 'Student login succeeds (200)');
const stuToken = stuLogin.json.accessToken;
const stuRefresh = stuLogin.json.refreshToken;
const stuTenantId = stuLogin.json.activeTenant?.tenantId;
const stuUserId = stuLogin.json.user?.userId;
assert(Boolean(stuTenantId && stuUserId), 'Student login resolved tenantId and userId');
assert(stuLogin.json.user?.roles?.includes('STUDENT'), 'Student login resolved STUDENT role');

const coachLogin = await api('/api/v1/auth/mobile/login', {
  method: 'POST',
  body: { phoneNumber: data.coach, password: data.password, idDevice: 'rls-coach-1', platform: 'IOS' },
});
assert(coachLogin.status === 200 && coachLogin.json?.accessToken, 'Coach login succeeds (200)');
const coachToken = coachLogin.json.accessToken;
assert(coachLogin.json.user?.roles?.includes('COACH'), 'Coach login resolved COACH role');

// 4. Verify preauth scoping in DB: setting app.preauth_user_id only exposes that user's memberships, never role tables
const scopedCheck = psqlQuery('phase5_app', `
  BEGIN;
  SELECT set_config('app.preauth_user_id', '${stuUserId}', true);
  SELECT (SELECT count(*) FROM core.tenant_membership WHERE user_id <> '${stuUserId}'::uuid)::text
      || ',' || (SELECT count(*) FROM security.role)::text
      || ',' || (SELECT count(*) FROM security.user_role)::text
      || ',' || (SELECT count(*) FROM security.role_permission)::text;
  COMMIT;
`).split(/\r?\n/).find(l => /^\d+,\d+,\d+,\d+$/.test(l));
assert(scopedCheck === '0,0,0,0', 'app.preauth_user_id never exposes other users memberships or any role/permission tables');

// 5. Tenant listing & selection + foreign tenant rejection
const tenantsRes = await api('/api/v1/auth/tenants', { token: stuToken });
assert(tenantsRes.status === 200 && Array.isArray(tenantsRes.json) && tenantsRes.json.length >= 1, 'GET /api/v1/auth/tenants returns memberships');

const selectOk = await api('/api/v1/auth/mobile/tenants/select', {
  method: 'POST',
  token: stuToken,
  body: { tenantId: stuTenantId },
});
assert(selectOk.status === 200 && selectOk.json?.accessToken, 'POST /api/v1/auth/mobile/tenants/select succeeds for authorized tenant');

const selectForeign = await api('/api/v1/auth/mobile/tenants/select', {
  method: 'POST',
  token: stuToken,
  body: { tenantId: '00000000-0000-4000-8000-000000009999' },
});
assert(selectForeign.status === 403 || selectForeign.status === 404, `Cross-tenant selection rejected (${selectForeign.status})`);

// 6. Refresh token rotation + replay rejection
const refreshOk = await api('/api/v1/auth/mobile/refresh', {
  method: 'POST',
  body: { refreshToken: stuRefresh },
});
assert(refreshOk.status === 200 && refreshOk.json?.accessToken && refreshOk.json?.refreshToken && refreshOk.json.refreshToken !== stuRefresh, 'Refresh token rotation succeeds');

const refreshReplay = await api('/api/v1/auth/mobile/refresh', {
  method: 'POST',
  body: { refreshToken: stuRefresh },
});
assert(refreshReplay.status === 401, 'Replaying rotated refresh token is rejected (401)');

const freshStuToken = refreshOk.json.accessToken;

// 7. Connection pool isolation under concurrent authenticated & unauthenticated calls
const poolResults = await Promise.all([
  api('/api/v1/game/v7/missions/daily', { token: freshStuToken }),
  api('/api/v1/game/v7/missions/daily'),
  api('/api/v1/game/v7/missions/daily', { token: freshStuToken }),
  api('/api/v1/game/v7/missions/daily'),
]);
assert(
  poolResults[0].status === 200 && poolResults[1].status === 401 && poolResults[2].status === 200 && poolResults[3].status === 401,
  'Connection pool tenant context does not leak between authenticated and unauthenticated requests'
);
const studentId = poolResults[0].json.assignment.studentId;

// 8. Coach attendance confirmation (200) vs Student self-confirmation (403)
const stuAttend = await api('/api/v1/game/v7/missions/attendance/confirm', {
  method: 'POST',
  token: freshStuToken,
  body: { studentId, classSessionId: data.session, idempotencyKey: crypto.randomUUID() },
});
assert(stuAttend.status === 403, 'Student self-confirming attendance is rejected (403)');

const coachAttend = await api('/api/v1/game/v7/missions/attendance/confirm', {
  method: 'POST',
  token: coachToken,
  body: { studentId, classSessionId: data.session, idempotencyKey: crypto.randomUUID() },
});
assert(coachAttend.status === 200 && coachAttend.json?.confirmed === true, 'Coach confirming attendance succeeds (200)');

console.log('ALL RLS & LIVE AUTH SECURITY CHECKS PASSED');
