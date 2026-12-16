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

function psqlQuery(sql) {
  return execFileSync(
    PSQL,
    ['-h', '127.0.0.1', '-p', '55436', '-U', 'postgres', '-d', 'taeklink_v7_test_phase5', '-t', '-A', '-c', sql],
    { encoding: 'utf8' }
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

// Login student & coach
const stuLogin = await api('/api/v1/auth/mobile/login', {
  method: 'POST',
  body: { phoneNumber: data.student, password: data.password, idDevice: 'conc-stu', platform: 'ANDROID' },
});
assert(stuLogin.status === 200, `Student login succeeds (got ${stuLogin.status}: ${stuLogin.text})`);
const stuToken = stuLogin.json.accessToken;

const coachLogin = await api('/api/v1/auth/mobile/login', {
  method: 'POST',
  body: { phoneNumber: data.coach, password: data.password, idDevice: 'conc-coach', platform: 'IOS' },
});
assert(coachLogin.status === 200, `Coach login succeeds (got ${coachLogin.status}: ${coachLogin.text})`);
const coachToken = coachLogin.json.accessToken;

// Ensure active run exists to test combat snapshot immutability
let activeRunRes = await api('/api/v1/game/v7/runs/active', { token: stuToken });
if (activeRunRes.status !== 200 || !activeRunRes.json?.runId) {
  activeRunRes = await api('/api/v1/game/v7/runs', {
    method: 'POST',
    token: stuToken,
    body: { chapterId: 'ch1_dojo' },
  });
}
assert(activeRunRes.status === 200 && activeRunRes.json?.runId, 'Active V7 combat run exists');
const initialCombatStats = JSON.stringify(activeRunRes.json.combatStats);

// Reset student's daily PHY_1/PHY_2/PHY_3 entitlements or read current state cleanly:
// Use a fresh synthetic student or inspect current daily state
const dailyRes = await api('/api/v1/game/v7/missions/daily', { token: stuToken });
assert(dailyRes.status === 200, 'Fetched daily missions');
const assignment = dailyRes.json.assignment;
const studentId = assignment.studentId;
const dailyAssignmentId = assignment.slots[0].dailyAssignmentId;

// Helper to get DB snapshot for student
function getDbSnapshot() {
  const raw = psqlQuery(`
    SELECT coalesce(w.gold_g, 0) || ',' || p.account_xp || ',' ||
           (SELECT count(*) FROM game.game_v7_reward_claim rc WHERE rc.student_id = p.student_id) || ',' ||
           (SELECT coalesce(round((f.p_str + f.p_end + f.p_spd + f.p_ref + f.p_acc + f.p_int)::numeric, 6), 0)
            FROM game.game_v7_student_stat_form f WHERE f.student_id = p.student_id)
    FROM game.game_profile p
    LEFT JOIN game.game_wallet w ON w.student_id = p.student_id AND w.tenant_id = p.tenant_id
    WHERE p.student_id = '${studentId}'::uuid;
  `);
  const [coins, exp, claims, statXp] = raw.split(',').map(Number);
  return { coins, exp, claims, statXp };
}

// Reset PHY_2, PHY_3 entitlements, test claim keys, and expire dangling attempts for clean concurrency stress
psqlQuery(`
  UPDATE game.game_mission_attempt
  SET status = 'EXPIRED'
  WHERE student_id = '${studentId}'::uuid AND status IN ('CREATED', 'ACTIVE');
  DELETE FROM game.game_wallet_ledger
  WHERE student_id = '${studentId}'::uuid
    AND (ref_id LIKE 'MISSION:${dailyAssignmentId}:PHY_2:%'
      OR ref_id LIKE 'MISSION:${dailyAssignmentId}:PHY_3:%'
      OR ref_id LIKE 'MISSION:${dailyAssignmentId}:KNW_1:%');
  DELETE FROM game.game_v7_reward_claim
  WHERE student_id = '${studentId}'::uuid
    AND (claim_key LIKE 'MISSION:${dailyAssignmentId}:PHY_2:%'
      OR claim_key LIKE 'MISSION:${dailyAssignmentId}:PHY_3:%'
      OR claim_key LIKE 'MISSION:${dailyAssignmentId}:KNW_1:%');
  UPDATE game.game_v7_student_stat_form
  SET daily_stat_points_used = 0
  WHERE student_id = '${studentId}'::uuid;
  UPDATE game.game_v7_mission_entitlement
  SET status = CASE
        WHEN slot_id = 'KNW_1' AND entitlement_index = 0 THEN 'AVAILABLE'
        WHEN slot_id IN ('PHY_2', 'PHY_3') AND entitlement_index < 3 THEN 'AVAILABLE'
        ELSE 'LOCKED'
      END,
      reserved_attempt_id = NULL,
      consumed_attempt_id = NULL,
      unlock_proof_id = NULL
  WHERE daily_assignment_id = '${dailyAssignmentId}'::uuid
    AND slot_id IN ('PHY_2', 'PHY_3', 'KNW_1');
`);

// 1. Two devices calling start concurrently on PHY_2 entitlement 0
const [startA, startB] = await Promise.all([
  api('/api/v1/game/v7/missions/attempts/start', {
    method: 'POST',
    token: stuToken,
    body: { dailyAssignmentId, slotId: 'PHY_2', entitlementIndex: 0, difficulty: 'EASY', deviceId: 'dev-A', expectedRevision: assignment.revision, idempotencyKey: crypto.randomUUID() },
  }),
  api('/api/v1/game/v7/missions/attempts/start', {
    method: 'POST',
    token: stuToken,
    body: { dailyAssignmentId, slotId: 'PHY_2', entitlementIndex: 0, difficulty: 'EASY', deviceId: 'dev-B', expectedRevision: assignment.revision, idempotencyKey: crypto.randomUUID() },
  }),
]);
const startSuccesses = [startA, startB].filter(r => r.status === 200);
assert(startSuccesses.length === 1, `Concurrent two-device start allows exactly 1 winner (statuses: ${startA.status}, ${startB.status})`);
const attempt = startSuccesses[0].json.attempt;
const cfg = startSuccesses[0].json.challengeConfig;

// 2. Two concurrent finish requests on the SAME attempt (different idempotency keys) + retry with same key
const snapBeforeFinish = getDbSnapshot();
const finishKey1 = crypto.randomUUID();
const finishKey2 = crypto.randomUUID();
const finishBody = (idempotencyKey) => ({
  deviceId: attempt.lease.deviceId,
  leaseToken: attempt.lease.leaseToken,
  algorithmVersion: cfg.algorithmVersion,
  validCount: cfg.targetCount,
  maxCombo: cfg.targetCount,
  missCount: 0,
  qualityFactor: 0.9,
  clientElapsedMs: 4500,
  idempotencyKey,
  eventsSummary: { totalEvents: cfg.targetCount, hitCount: cfg.targetCount, missCount: 0, invalidCount: 0, unscorableCount: 0, avgQualityScore: 0.9 },
});

const [fin1, fin2] = await Promise.all([
  api(`/api/v1/game/v7/missions/attempts/${attempt.attemptId}/finish`, { method: 'POST', token: stuToken, body: finishBody(finishKey1) }),
  api(`/api/v1/game/v7/missions/attempts/${attempt.attemptId}/finish`, { method: 'POST', token: stuToken, body: finishBody(finishKey2) }),
]);
const finSuccesses = [fin1, fin2].filter(r => r.status === 200);
assert(finSuccesses.length === 1, `Concurrent finish allows exactly 1 winner (${fin1.status}, ${fin2.status})`);

// Retry lost HTTP response with the winning idempotencyKey
const winningKey = fin1.status === 200 ? finishKey1 : finishKey2;
const finRetry = await api(`/api/v1/game/v7/missions/attempts/${attempt.attemptId}/finish`, {
  method: 'POST', token: stuToken, body: finishBody(winningKey),
});
assert(finRetry.status === 200, `Retry of finish with winning idempotencyKey returns 200 (got ${finRetry.status})`);

const snapAfterFinish = getDbSnapshot();
assert(snapAfterFinish.claims === snapBeforeFinish.claims + 1, `Exactly 1 reward claim created (${snapBeforeFinish.claims} -> ${snapAfterFinish.claims})`);
assert(snapAfterFinish.coins === snapBeforeFinish.coins + 35, `Coins credited once without double-credit (${snapBeforeFinish.coins} -> ${snapAfterFinish.coins})`);

// 3. Concurrent wallet/EXP & stat updates across PHY_2[1] finish + KNW_1 quiz submit simultaneously
const dNow = (await api('/api/v1/game/v7/missions/daily', { token: stuToken })).json;
const s2 = await api('/api/v1/game/v7/missions/attempts/start', {
  method: 'POST', token: stuToken,
  body: { dailyAssignmentId, slotId: 'PHY_2', entitlementIndex: 1, difficulty: 'EASY', deviceId: 'dev-A', expectedRevision: dNow.assignment.revision, idempotencyKey: crypto.randomUUID() },
});
const qDailyStart = await api('/api/v1/game/v7/quiz/sessions/start', {
  method: 'POST', token: stuToken,
  body: { purpose: 'DAILY', mode: 'COUNT', group: 'TKD_KNOWLEDGE', dailyAssignmentId, targetSlotId: 'KNW_1', difficulty: 'EASY' },
});
assert(s2.status === 200 && qDailyStart.status === 200, `Started PHY_2[1] (${s2.status}) and KNW_1 (${qDailyStart.status})`);
const a2 = s2.json.attempt, c2 = s2.json.challengeConfig;
const qDailySession = qDailyStart.json.session;
const qDailyAnswers = qDailySession.questions.map(({ questionId }) => ({
  questionId,
  selectedOptionId: questionId.startsWith('20000000') ? ['', 'A', 'B', 'TRUE'][Number(questionId.slice(-1))] : 'TRUE',
}));

const snapBeforeParallel = getDbSnapshot();
const p2Key = crypto.randomUUID();
const pQuizKey = crypto.randomUUID();
const p2Body = { deviceId: 'dev-A', leaseToken: a2.lease.leaseToken, algorithmVersion: c2.algorithmVersion, validCount: c2.targetCount, maxCombo: c2.targetCount, missCount: 0, qualityFactor: 0.9, clientElapsedMs: 4500, idempotencyKey: p2Key, eventsSummary: { totalEvents: c2.targetCount, hitCount: c2.targetCount, missCount: 0, invalidCount: 0, unscorableCount: 0, avgQualityScore: 0.9 } };
const pQuizBody = { answers: qDailyAnswers, idempotencyKey: pQuizKey, clientElapsedMs: 3000 };

let [p2, pQuiz] = await Promise.all([
  api(`/api/v1/game/v7/missions/attempts/${a2.attemptId}/finish`, { method: 'POST', token: stuToken, body: p2Body }),
  api(`/api/v1/game/v7/quiz/sessions/${qDailySession.quizSessionId}/submit`, { method: 'POST', token: stuToken, body: pQuizBody }),
]);
assert(p2.status === 200 || pQuiz.status === 200, `At least one parallel reward succeeded (${p2.status}, ${pQuiz.status})`);
if (p2.status !== 200) {
  const snapMid = getDbSnapshot();
  assert(snapMid.claims === snapBeforeParallel.claims + 1, 'Rolled back loser left zero partial reward');
  p2 = await api(`/api/v1/game/v7/missions/attempts/${a2.attemptId}/finish`, { method: 'POST', token: stuToken, body: p2Body });
}
if (pQuiz.status !== 200) {
  const snapMid = getDbSnapshot();
  assert(snapMid.claims === snapBeforeParallel.claims + 1, 'Rolled back loser left zero partial reward');
  pQuiz = await api(`/api/v1/game/v7/quiz/sessions/${qDailySession.quizSessionId}/submit`, { method: 'POST', token: stuToken, body: pQuizBody });
}
assert(p2.status === 200 && pQuiz.status === 200, `Parallel PHY_2 finish (${p2.status}) and KNW_1 quiz submit (${pQuiz.status}) resolved cleanly`);
const snapAfterParallel = getDbSnapshot();
assert(snapAfterParallel.claims === snapBeforeParallel.claims + 2, `Parallel wallet/EXP/stat updates created 2 distinct reward claims (${snapBeforeParallel.claims} -> ${snapAfterParallel.claims})`);
assert(snapAfterParallel.coins > snapBeforeParallel.coins, `Parallel coins credited without lost update (${snapBeforeParallel.coins} -> ${snapAfterParallel.coins})`);
assert(snapAfterParallel.statXp > snapBeforeParallel.statXp, `Stat XP increased without lost update (${snapBeforeParallel.statXp} -> ${snapAfterParallel.statXp})`);

// Consume PHY_2[2] (3rd FREE entitlement) before unlocking PHY_2[3] via Quiz
const dBeforeUnlock = (await api('/api/v1/game/v7/missions/daily', { token: stuToken })).json;
const sFree3 = await api('/api/v1/game/v7/missions/attempts/start', {
  method: 'POST', token: stuToken,
  body: { dailyAssignmentId, slotId: 'PHY_2', entitlementIndex: 2, difficulty: 'EASY', deviceId: 'dev-A', expectedRevision: dBeforeUnlock.assignment.revision, idempotencyKey: crypto.randomUUID() },
});
assert(sFree3.status === 200, `Started PHY_2[2] (${sFree3.status})`);
const aFree3 = sFree3.json.attempt, cFree3 = sFree3.json.challengeConfig;
const fFree3 = await api(`/api/v1/game/v7/missions/attempts/${aFree3.attemptId}/finish`, {
  method: 'POST', token: stuToken,
  body: { deviceId: 'dev-A', leaseToken: aFree3.lease.leaseToken, algorithmVersion: cFree3.algorithmVersion, validCount: cFree3.targetCount, maxCombo: cFree3.targetCount, missCount: 0, qualityFactor: 0.9, clientElapsedMs: 4500, idempotencyKey: crypto.randomUUID(), eventsSummary: { totalEvents: cFree3.targetCount, hitCount: cFree3.targetCount, missCount: 0, invalidCount: 0, unscorableCount: 0, avgQualityScore: 0.9 } },
});
assert(fFree3.status === 200, 'Finished PHY_2[2]');

// Verify daily stat cap is never breached
const statPointsUsed = Number(psqlQuery(`SELECT daily_stat_points_used FROM game.game_v7_student_stat_form WHERE student_id = '${studentId}'::uuid;`));
assert(statPointsUsed <= 6.0, `Daily stat growth cap respected under parallel updates (${statPointsUsed} <= 6.0)`);

// 4. Concurrent quiz unlock proof replay
const qStart = await api('/api/v1/game/v7/quiz/sessions/start', {
  method: 'POST', token: stuToken,
  body: { purpose: 'UNLOCK', mode: 'COUNT', group: 'TKD_KNOWLEDGE', dailyAssignmentId, targetSlotId: 'PHY_2', targetEntitlementIndex: 3, difficulty: 'EASY' },
});
assert(qStart.status === 200, 'Started unlock quiz session');
const qSession = qStart.json.session;
const qAnswers = qSession.questions.map(({ questionId }) => ({
  questionId,
  selectedOptionId: questionId.startsWith('20000000') ? ['', 'A', 'B', 'TRUE'][Number(questionId.slice(-1))] : 'TRUE',
}));
const [qSub1, qSub2] = await Promise.all([
  api(`/api/v1/game/v7/quiz/sessions/${qSession.quizSessionId}/submit`, {
    method: 'POST', token: stuToken, body: { answers: qAnswers, idempotencyKey: crypto.randomUUID(), clientElapsedMs: 3000 },
  }),
  api(`/api/v1/game/v7/quiz/sessions/${qSession.quizSessionId}/submit`, {
    method: 'POST', token: stuToken, body: { answers: qAnswers, idempotencyKey: crypto.randomUUID(), clientElapsedMs: 3000 },
  }),
]);
assert([qSub1, qSub2].some(r => r.status === 200), 'Quiz unlock submit succeeded under concurrent replay');
const entState = psqlQuery(`SELECT status FROM game.game_v7_mission_entitlement WHERE daily_assignment_id = '${dailyAssignmentId}'::uuid AND slot_id = 'PHY_2' AND entitlement_index = 3;`);
assert(entState === 'AVAILABLE', 'Target entitlement 3 unlocked exactly once');

// 5. Concurrent attendance confirmation replay
const snapBeforeAtt = getDbSnapshot();
const [att1, att2] = await Promise.all([
  api('/api/v1/game/v7/missions/attendance/confirm', {
    method: 'POST', token: coachToken, body: { studentId, classSessionId: data.session, idempotencyKey: crypto.randomUUID() },
  }),
  api('/api/v1/game/v7/missions/attendance/confirm', {
    method: 'POST', token: coachToken, body: { studentId, classSessionId: data.session, idempotencyKey: crypto.randomUUID() },
  }),
]);
assert(att1.status === 200 && att2.status === 200 && att1.json.claimId === att2.json.claimId, 'Concurrent attendance confirm returns identical claimId');
const snapAfterAtt = getDbSnapshot();
assert(snapAfterAtt.claims === snapBeforeAtt.claims, 'Idempotent attendance replay produced 0 extra reward claims');

// 6. Active combat snapshot immutability check
const activeAfter = await api('/api/v1/game/v7/runs/active', { token: stuToken });
assert(activeAfter.status === 200 && JSON.stringify(activeAfter.json.combatStats) === initialCombatStats, 'Active V7 combat run snapshot remained immutable across concurrent mission rewards');

console.log('ALL LIVE HTTP CONCURRENCY CHECKS PASSED');
