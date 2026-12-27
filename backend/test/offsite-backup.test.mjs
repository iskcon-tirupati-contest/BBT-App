// The daily copy to the storage bucket, against a pretend AWS. Needs no database and no internet.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { mkdirSync, mkdtempSync, rmSync, utimesSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { offsiteBackup, sign } from '../scripts/offsite-backup.mjs';

test("signature matches the example in Amazon's S3 documentation", () => {
  const h = sign({
    method: 'GET', url: 'https://examplebucket.s3.amazonaws.com/test.txt', headers: { range: 'bytes=0-9' }, region: 'us-east-1',
    creds: { id: 'AKIAIOSFODNN7EXAMPLE', secret: 'wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY' }, now: new Date('2013-05-24T00:00:00Z'),
  });
  assert.match(h.authorization, /Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41$/);
});

test('sends the newest dump daily, every other file once, and carries on after a failure', async () => {
  const W = mkdtempSync(join(tmpdir(), 'bbt-offsite-')), puts = [];
  let refuse = '';
  const aws = http.createServer((req, res) => {
    let n = 0;
    req.on('data', d => (n += d.length)).on('end', () => {
      if (req.url === '/latest/api/token') return res.end('tok');
      if (req.url.startsWith('/latest/meta-data/')) {
        if (req.headers['x-aws-ec2-metadata-token'] !== 'tok') { res.statusCode = 401; return res.end(); }
        return res.end(req.url.endsWith('/') ? 'role' : JSON.stringify({ AccessKeyId: 'A', SecretAccessKey: 'S', Token: 'T' }));
      }
      if (refuse && req.url.includes(refuse)) { res.statusCode = 403; return res.end('<Error><Code>AccessDenied</Code></Error>'); }
      assert.equal(req.headers['x-amz-security-token'], 'T');
      puts.push(`${req.method} ${req.url} ${n}`);
      res.end();
    });
  });
  await new Promise(r => aws.listen(0, '127.0.0.1', r));
  try {
    const url = `http://127.0.0.1:${aws.address().port}`;
    for (const d of ['db', 'docs', 'photos']) mkdirSync(join(W, d));
    writeFileSync(join(W, 'db/bbt-20261226-021501.dump'), 'old');
    writeFileSync(join(W, 'db/bbt-20261227-021501.dump'), 'newest');
    writeFileSync(join(W, 'docs/a'), '12');
    writeFileSync(join(W, 'photos/b.jpg'), '123');
    const env = { AWS_S3_BUCKET: 'x', AWS_REGION: 'ap-south-1', S3_URL: url, IMDS_URL: url, BACKUP_DIR: join(W, 'db'), OFFSITE_DIRS: `documents=${W}/docs,photos=${W}/photos`, OFFSITE_STATE: join(W, 'state.json') };
    const run = () => offsiteBackup(env, () => {});
    const db = 'PUT /db/bbt-20261227-021501.dump 6';

    refuse = 'b.jpg';
    await assert.rejects(run, /photos\/b\.jpg refused: 403 AccessDenied/);
    assert.deepEqual(puts.splice(0), [db, 'PUT /documents/a 2']);
    refuse = '';
    await run();
    assert.deepEqual(puts.splice(0), [db, 'PUT /photos/b.jpg 3'], 'only what was missing');
    writeFileSync(join(W, 'docs/a'), 'changed');
    await run();
    assert.deepEqual(puts.splice(0), [db, 'PUT /documents/a 7']);

    const old = new Date(Date.now() - 48 * 3600e3);
    utimesSync(join(W, 'db/bbt-20261227-021501.dump'), old, old);
    await assert.rejects(run, /older than a day/);
  } finally { aws.closeAllConnections(); aws.close(); rmSync(W, { recursive: true, force: true }); }
});
