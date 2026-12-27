#!/usr/bin/env node
// Daily copy of the backups to a storage bucket outside the server. Runs after scripts/backup.sh.
//   - the newest database dump, as db/<file name> (one per day, never deleted here)
//   - staff documents, attendance photos and book covers: each file once, again only if it changed
// No keys: the Lightsail instance is attached to the bucket, and AWS gives this server short-lived credentials.
// env: AWS_S3_BUCKET, AWS_REGION (required); BACKUP_DIR, OFFSITE_DIRS, OFFSITE_STATE (optional).
import { createHash, createHmac } from 'node:crypto';
import { existsSync, readFileSync, readdirSync, renameSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

const sha = d => createHash('sha256').update(d).digest('hex');
const hmac = (k, d) => createHmac('sha256', k).update(d).digest();
const enc = s => encodeURIComponent(s).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());

/** AWS Signature Version 4 for one S3 request. Returns the headers to send (host is added by fetch). */
export function sign({ method, url, headers = {}, body = '', region, creds, now = new Date() }) {
  const u = new URL(url), stamp = now.toISOString().replace(/[-:]|\.\d{3}/g, ''), day = stamp.slice(0, 8);
  const h = { ...headers, 'x-amz-content-sha256': sha(body), 'x-amz-date': stamp, ...(creds.token ? { 'x-amz-security-token': creds.token } : {}) };
  const all = { ...Object.fromEntries(Object.entries(h).map(([k, v]) => [k.toLowerCase(), String(v).trim()])), host: u.host };
  const names = Object.keys(all).sort(), signed = names.join(';');
  const canonical = [method, u.pathname, u.search.slice(1), ...names.map(n => `${n}:${all[n]}`), '', signed, h['x-amz-content-sha256']].join('\n');
  const scope = `${day}/${region}/s3/aws4_request`;
  const key = ['s3', 'aws4_request'].reduce(hmac, hmac(hmac('AWS4' + creds.secret, day), region));
  const signature = createHmac('sha256', key).update(['AWS4-HMAC-SHA256', stamp, scope, sha(canonical)].join('\n')).digest('hex');
  return { ...h, authorization: `AWS4-HMAC-SHA256 Credential=${creds.id}/${scope},SignedHeaders=${signed},Signature=${signature}` };
}

async function instanceCreds(base) {
  const get = async (path, init) => {
    const r = await fetch(base + path, { ...init, signal: AbortSignal.timeout(5000) });
    if (!r.ok) throw new Error(`server credentials not available (${r.status})`);
    return r.text();
  };
  const headers = { 'x-aws-ec2-metadata-token': await get('/latest/api/token', { method: 'PUT', headers: { 'x-aws-ec2-metadata-token-ttl-seconds': '300' } }) };
  const path = '/latest/meta-data/iam/security-credentials/';
  const role = (await get(path, { headers })).trim().split('\n')[0];
  const c = JSON.parse(await get(path + role, { headers }));
  return { id: c.AccessKeyId, secret: c.SecretAccessKey, token: c.Token };
}

export async function offsiteBackup(env = process.env, log = console.log) {
  const { AWS_S3_BUCKET: bucket, AWS_REGION: region } = env;
  if (!bucket || !region) throw new Error('AWS_S3_BUCKET and AWS_REGION required');
  const base = env.S3_URL || `https://${bucket}.s3.${region}.amazonaws.com`; // S3_URL and IMDS_URL: tests only
  const creds = await instanceCreds(env.IMDS_URL || 'http://169.254.169.254');
  const put = async (key, file) => {
    const body = readFileSync(file), url = `${base}/${key.split('/').map(enc).join('/')}`;
    const r = await fetch(url, { method: 'PUT', body, headers: sign({ method: 'PUT', url, body, region, creds }), signal: AbortSignal.timeout(120000) });
    if (!r.ok) throw new Error(`upload of ${key} refused: ${r.status} ${(await r.text()).match(/<Code>(\w+)/)?.[1] ?? ''}`);
  };

  // The database first: it matters most.
  const dir = env.BACKUP_DIR || '/var/backups/bbt';
  const dump = readdirSync(dir).filter(f => /^bbt-[\d-]+\.dump$/.test(f)).sort().pop();
  if (!dump) throw new Error(`no database dump in ${dir}`);
  if (Date.now() - statSync(join(dir, dump)).mtimeMs > 26 * 3600e3) throw new Error(`newest dump ${dump} is older than a day: check scripts/backup.sh`);
  await put(`db/${dump}`, join(dir, dump));

  const stateFile = env.OFFSITE_STATE || '/home/ubuntu/.bbt-offsite.json';
  const state = existsSync(stateFile) ? JSON.parse(readFileSync(stateFile, 'utf8')) : {};
  const done = (state.bucket === bucket && state.done) || {}; // a new bucket starts from the beginning
  let sent = 0;
  try {
    for (const pair of (env.OFFSITE_DIRS || 'documents=/home/ubuntu/bbt-documents,photos=/home/ubuntu/bbt-photos,covers=/home/ubuntu/bbt-covers').split(',')) {
      const [name, folder] = pair.split('=');
      for (const e of readdirSync(folder, { withFileTypes: true })) {
        if (!e.isFile()) continue;
        const file = join(folder, e.name), key = `${name}/${e.name}`, s = statSync(file), mark = `${s.size}-${Math.round(s.mtimeMs)}`;
        if (done[key] === mark) continue;
        await put(key, file);
        done[key] = mark;
        sent++;
      }
    }
  } finally { // keep what was sent, even if a later file fails
    writeFileSync(stateFile + '.part', JSON.stringify({ bucket, done }), { mode: 0o600 });
    renameSync(stateFile + '.part', stateFile);
  }
  log(`[offsite] ok ${new Date().toISOString()} ${dump} and ${sent} new files`);
  return { dump, sent };
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href)
  offsiteBackup().catch(e => { console.error(`[offsite] FAILED ${new Date().toISOString()}: ${e.message}`); process.exit(1); });
