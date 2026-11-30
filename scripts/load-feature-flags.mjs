// Node 20+. Run only against a designated load-test environment.
import { readFile } from 'node:fs/promises';
import { performance } from 'node:perf_hooks';
const base = process.env.FEATURE_FLAG_BASE_URL?.replace(/\/$/, '');
const tokenFile = process.env.FEATURE_FLAG_TOKENS_FILE;
const users = Number(process.argv[2] ?? 100);
const duration = Number(process.env.FEATURE_FLAG_DURATION_SECONDS ?? 60);
if (!base || !tokenFile || !Number.isInteger(users) || users < 1 || !Number.isFinite(duration) || duration < 1)
 throw Error('Set FEATURE_FLAG_BASE_URL (including /api/v1), FEATURE_FLAG_TOKENS_FILE (JSON array), and optionally duration. Pass concurrency as argument.');
const tokens = JSON.parse(await readFile(tokenFile, 'utf8'));
if (!Array.isArray(tokens) || tokens.length < users || tokens.some(token => typeof token !== 'string' || !token))
 throw Error('Provide one valid token per simulated user. Backend limits streams per user; tokens must represent enough distinct users.');
const abort = new AbortController();
const timer = setTimeout(() => abort.abort(), duration * 1000);
const handshake = [], propagation = [];
let opened = 0, frames = 0, errors = 0, completed = 0;
const statuses = {};
const percentile = (values, percent) => values.length ? [...values].sort((a,b) => a-b)[Math.min(values.length-1,Math.floor(values.length*percent))] : null;
const started = performance.now();
await Promise.all(Array.from({ length: users }, async (_, index) => {
 const began = performance.now();
 try {
  const response = await fetch(base + '/activity-features/events', {
   headers: { Authorization: 'Bearer ' + tokens[index], Accept: 'text/event-stream' }, signal: abort.signal,
  });
  statuses[response.status] = (statuses[response.status] ?? 0) + 1;
  if (!response.ok || !response.body) { errors++; return; }
  opened++; handshake.push(performance.now()-began);
  const reader = response.body.getReader(); const decoder = new TextDecoder(); let buffer = '';
  try {
   while (!abort.signal.aborted) {
    const {done,value} = await reader.read(); if (done) { completed++; break; }
    buffer += decoder.decode(value,{stream:true});
    if (buffer.length > 1024*1024) throw Error('Oversized frame');
    const parts = buffer.split(/\r?\n\r?\n/); buffer = parts.pop() ?? '';
    for (const part of parts) {
     const data = part.split(/\r?\n/).filter(line=>line.startsWith('data:')).map(line=>line.slice(5).trimStart()).join('\n');
     if (!data) continue;
     const snapshot = JSON.parse(data); frames++;
     // Transport latency estimate; host clocks must be synchronized.
     if (typeof snapshot.serverTime === 'number') propagation.push(Date.now()-snapshot.serverTime);
    }
   }
  }finally { await reader.cancel().catch(()=>{}); reader.releaseLock(); }
 }catch(error) { if (!abort.signal.aborted) errors++; }
}));
clearTimeout(timer);
console.log(JSON.stringify({ users, seconds: (performance.now()-started)/1000, opened, completed, frames, errors, statuses,
 handshakeMs: { p50: percentile(handshake,.5), p95: percentile(handshake,.95), p99: percentile(handshake,.99) },
 transportMs: { p50: percentile(propagation,.5), p95: percentile(propagation,.95), p99: percentile(propagation,.99) },
 note: 'Sample backend metrics separately for CPU, memory, database snapshot count and Redis hit rate. These frame timestamps measure transport, not admin-commit-to-render latency.' },null,2));
