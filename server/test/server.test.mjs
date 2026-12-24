import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, before, test } from 'node:test';
import { createDigitalServer } from '../src/index.mjs';
import { sha256 } from '../src/security.mjs';

let app;
let baseUrl;
let tmpRoot;

before(async () => {
  tmpRoot = fs.mkdtempSync(path.join(os.tmpdir(), 'digital-server-test-'));
  app = createDigitalServer({
    port: 0,
    host: '127.0.0.1',
    dataDir: path.join(tmpRoot, 'data'),
    storageDir: path.join(tmpRoot, 'storage'),
    backupDir: path.join(tmpRoot, 'backups'),
    adminBootstrapPasscode: 'test-admin-secret-2026',
  });
  const addr = await app.start();
  baseUrl = `http://127.0.0.1:${addr.port}`;
});

after(async () => {
  await app.stop();
  fs.rmSync(tmpRoot, { recursive: true, force: true });
});

async function jsonReq(route, options = {}) {
  const res = await fetch(`${baseUrl}${route}`, {
    ...options,
    headers: { 'content-type': 'application/json', ...(options.headers || {}) },
  });
  const body = await res.json().catch(() => ({}));
  return { status: res.status, body };
}

test('health endpoint & remote feature flags exclude phone auth', async () => {
  const health = await jsonReq('/health');
  assert.equal(health.status, 200);
  assert.equal(health.body.status, 'ok');

  const cfg = await jsonReq('/v1/config/flags');
  assert.equal(cfg.status, 200);
  assert.equal(cfg.body.authMethods.phoneAuthSupported, false);
  assert.equal(cfg.body.flags.e2ee_enabled.enabled, true);
  assert.equal(cfg.body.flags.channels_module.enabled, true);
});

test('email registration, OTP verification, login, encrypted message, group poll, channel, status, event, business & admin flow', async () => {
  // 1. Register user A & user B
  const regA = await jsonReq('/v1/auth/register', {
    method: 'POST',
    body: JSON.stringify({ email: 'alice@example.com', password: 'Password123!', displayName: 'أليس', username: 'alice_d' }),
  });
  assert.equal(regA.status, 201);
  assert.equal(regA.body.emailDelivery, 'BREVO_NOT_CONFIGURED'); // Honest status without key

  // Activate via DB challenge verification hash match
  const userA = app.db.list('users').find((u) => u.email === 'alice@example.com');
  assert.ok(userA);
  const emailHashA = sha256('alice@example.com');
  const chA = app.db.list('auth_challenges').find((c) => c.destinationHash === emailHashA && !c.consumedAt);
  chA.challengeHash = sha256(`${emailHashA}:email_verify:123456`);
  const verA = await jsonReq('/v1/auth/verify-email', {
    method: 'POST',
    body: JSON.stringify({ email: 'alice@example.com', otp: '123456', deviceName: 'Pixel 9' }),
  });
  assert.equal(verA.status, 200);
  const tokenA = verA.body.accessToken;
  const headersA = { authorization: `Bearer ${tokenA}` };

  // Register & verify user B
  await jsonReq('/v1/auth/register', {
    method: 'POST',
    body: JSON.stringify({ email: 'bob@example.com', password: 'Password123!', displayName: 'بوب', username: 'bob_d' }),
  });
  const emailHashB = sha256('bob@example.com');
  const chB = app.db.list('auth_challenges').find((c) => c.destinationHash === emailHashB && !c.consumedAt);
  chB.challengeHash = sha256(`${emailHashB}:email_verify:654321`);
  const verB = await jsonReq('/v1/auth/verify-email', {
    method: 'POST',
    body: JSON.stringify({ email: 'bob@example.com', otp: '654321', deviceName: 'Samsung S25' }),
  });
  const tokenB = verB.body.accessToken;
  const headersB = { authorization: `Bearer ${tokenB}` };

  // 2. Direct conversation + idempotent encrypted message
  const convRes = await jsonReq('/v1/conversations', {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({ peerUserId: verB.body.user.id }),
  });
  assert.equal(convRes.status, 201);
  const convId = convRes.body.conversation.id;

  const send1 = await jsonReq(`/v1/conversations/${convId}/messages`, {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({
      clientMessageId: 'dedup_001',
      ciphertextPayload: { alg: 'AES-256-GCM', iv: 'AAAA', ct: 'CIPHERTEXT_BLOB' },
    }),
  });
  assert.equal(send1.status, 201);
  assert.equal(send1.body.message.encrypted, true);

  const sendDup = await jsonReq(`/v1/conversations/${convId}/messages`, {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({
      clientMessageId: 'dedup_001',
      ciphertextPayload: { alg: 'AES-256-GCM', iv: 'AAAA', ct: 'CIPHERTEXT_BLOB' },
    }),
  });
  assert.equal(sendDup.status, 200);
  assert.equal(sendDup.body.deduplicated, true);

  // 3. Group with admins_only enforcement + Poll
  const grp = await jsonReq('/v1/groups', {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({ title: 'فريق ديجيتال', memberIds: [verB.body.user.id], adminsOnlySend: true }),
  });
  assert.equal(grp.status, 201);
  const grpId = grp.body.group.id;

  const blockedSend = await jsonReq(`/v1/conversations/${grpId}/messages`, {
    method: 'POST',
    headers: headersB,
    body: JSON.stringify({ text: 'محاولة إرسال كعضو عادي' }),
  });
  assert.equal(blockedSend.status, 403);

  const pollRes = await jsonReq(`/v1/groups/${grpId}/polls`, {
    method: 'POST',
    headers: headersA,
    body: JSON.stringify({ question: 'موعد الاجتماع؟', options: ['السبت', 'الأحد'], anonymous: true }),
  });
  assert.equal(pollRes.status, 201);
  const voteRes = await jsonReq(`/v1/polls/${pollRes.body.poll.id}/vote`, {
    method: 'POST',
    headers: headersB,
    body: JSON.stringify({ optionId: 'opt_1' }),
  });
  assert.equal(voteRes.status, 200);
  assert.equal(voteRes.body.poll.options[0].votes.length, 1);

  // 4. Community, Channel, Status, Event, Business, Backup
  const com = await jsonReq('/v1/communities', { method: 'POST', headers: headersA, body: JSON.stringify({ name: 'مجتمع المطورين' }) });
  assert.equal(com.status, 201);

  const chn = await jsonReq('/v1/channels', { method: 'POST', headers: headersA, body: JSON.stringify({ name: 'أخبار ديجيتال' }) });
  assert.equal(chn.status, 201);

  const sts = await jsonReq('/v1/status', { method: 'POST', headers: headersA, body: JSON.stringify({ type: 'text', text: 'مرحبًا من ديجيتال' }) });
  assert.equal(sts.status, 201);

  const evt = await jsonReq('/v1/events', { method: 'POST', headers: headersA, body: JSON.stringify({ title: 'إطلاق النسخة 1.0', startsAtUtc: '2027-01-10T18:00:00Z' }) });
  assert.equal(evt.status, 201);

  const rsvp = await jsonReq(`/v1/events/${evt.body.event.id}/rsvp`, { method: 'POST', headers: headersB, body: JSON.stringify({ response: 'going' }) });
  assert.equal(rsvp.status, 200);

  const prod = await jsonReq('/v1/business/catalog/items', { method: 'POST', headers: headersA, body: JSON.stringify({ name: 'باقة احترافية', priceAmount: 49 }) });
  assert.equal(prod.status, 201);

  // 5. Admin login, feature flag toggle & backup
  const adminLogin = await jsonReq('/v1/admin/login', { method: 'POST', body: JSON.stringify({ passcode: 'test-admin-secret-2026' }) });
  assert.equal(adminLogin.status, 200);
  const adminHeaders = { authorization: `Bearer ${adminLogin.body.adminToken}` };

  const flagPatch = await jsonReq('/v1/admin/flags', {
    method: 'PATCH',
    headers: adminHeaders,
    body: JSON.stringify({ key: 'promoted_channels', enabled: true }),
  });
  assert.equal(flagPatch.status, 200);
  assert.equal(flagPatch.body.flag.enabled, true);

  const backup = await jsonReq('/v1/admin/backup', { method: 'POST', headers: adminHeaders });
  assert.equal(backup.status, 201);
  assert.ok(fs.existsSync(backup.body.backup.path));
});

test('media signed URL upload & path traversal confinement', async () => {
  const login = await jsonReq('/v1/auth/login', { method: 'POST', body: JSON.stringify({ email: 'alice@example.com', password: 'Password123!' }) });
  const headers = { authorization: `Bearer ${login.body.accessToken}` };

  const intent = await jsonReq('/v1/media/upload-intent', {
    method: 'POST',
    headers,
    body: JSON.stringify({ fileName: '../../etc/passwd', contentType: 'text/plain', byteSize: 12 }),
  });
  assert.equal(intent.status, 201);
  const uploadTarget = intent.body.uploadUrl.replace(/^http:\/\/localhost:8080/, baseUrl);
  const uploadRes = await fetch(uploadTarget, { method: 'PUT', body: Buffer.from('hello world!') });
  assert.equal(uploadRes.status, 200);

  const dl = await jsonReq(`/v1/media/${intent.body.mediaId}/download-url`, { headers });
  assert.equal(dl.status, 200);
  const dlTarget = dl.body.downloadUrl.replace(/^http:\/\/localhost:8080/, baseUrl);
  const fileRes = await fetch(dlTarget);
  assert.equal(fileRes.status, 200);
  assert.equal(await fileRes.text(), 'hello world!');
});
