import assert from 'node:assert/strict';
import { after, before, describe, it } from 'node:test';
import { startApi } from './helpers.js';

describe('accounts and sessions', () => {
  let api;
  before(async () => { api = await startApi(); });
  after(() => api.close());

  it('registers an account and returns a token and the public user', async () => {
    const res = await api.call('POST', '/api/auth/register', {
      body: { name: '  Alex  ', email: 'Alex@Example.com', password: 'secret123' }
    });
    assert.equal(res.status, 201);
    assert.ok(res.body.token.length > 20);
    assert.equal(res.body.user.name, 'Alex');
    assert.equal(res.body.user.email, 'alex@example.com');
    assert.equal(res.body.user.passwordHash, undefined);
    assert.equal(res.body.user.password_hash, undefined);
  });

  it('never stores the password or the token in plain text', async () => {
    const res = await api.call('POST', '/api/auth/register', {
      body: { name: 'Plain', email: 'plain@example.com', password: 'secret123' }
    });
    const user = api.db.prepare('SELECT * FROM users WHERE email = ?').get('plain@example.com');
    assert.ok(!user.password_hash.includes('secret123'));
    assert.equal(api.db.prepare('SELECT 1 FROM sessions WHERE token_hash = ?').get(res.body.token), undefined);
  });

  it('rejects invalid registration data with field errors', async () => {
    const res = await api.call('POST', '/api/auth/register', { body: { name: 'A', email: 'nope', password: 'short' } });
    assert.equal(res.status, 400);
    assert.equal(res.body.error, 'validation');
    assert.deepEqual(Object.keys(res.body.fields).sort(), ['email', 'name', 'password']);
  });

  it('rejects a password without a digit', async () => {
    const res = await api.call('POST', '/api/auth/register', {
      body: { name: 'Alex', email: 'digitless@example.com', password: 'onlyletters' }
    });
    assert.equal(res.status, 400);
    assert.ok(res.body.fields.password);
  });

  it('rejects a second account with the same email (any letter case)', async () => {
    const body = { name: 'Dup', email: 'dup@example.com', password: 'secret123' };
    assert.equal((await api.call('POST', '/api/auth/register', { body })).status, 201);
    const again = await api.call('POST', '/api/auth/register', { body: { ...body, email: 'DUP@example.com' } });
    assert.equal(again.status, 409);
    assert.equal(again.body.error, 'email_taken');
  });

  it('signs in with the right password and refuses the wrong one', async () => {
    await api.call('POST', '/api/auth/register', { body: { name: 'Login', email: 'login@example.com', password: 'secret123' } });
    const ok = await api.call('POST', '/api/auth/login', { body: { email: 'LOGIN@example.com', password: 'secret123' } });
    assert.equal(ok.status, 200);
    const wrong = await api.call('POST', '/api/auth/login', { body: { email: 'login@example.com', password: 'wrongpass1' } });
    assert.equal(wrong.status, 401);
    assert.equal(wrong.body.error, 'invalid_credentials');
    const unknown = await api.call('POST', '/api/auth/login', { body: { email: 'ghost@example.com', password: 'wrongpass1' } });
    assert.deepEqual(unknown.body, wrong.body, 'must not reveal whether the email exists');
  });

  it('locks sign-in for a while after repeated failures', async () => {
    await api.call('POST', '/api/auth/register', { body: { name: 'Lock', email: 'lock@example.com', password: 'secret123' } });
    for (let i = 0; i < 5; i++) {
      await api.call('POST', '/api/auth/login', { body: { email: 'lock@example.com', password: 'badpass123' } });
    }
    const blocked = await api.call('POST', '/api/auth/login', { body: { email: 'lock@example.com', password: 'secret123' } });
    assert.equal(blocked.status, 429);
    api.clock.now += 11 * 60 * 1000;
    const later = await api.call('POST', '/api/auth/login', { body: { email: 'lock@example.com', password: 'secret123' } });
    assert.equal(later.status, 200);
  });

  it('returns the profile of the signed-in user, with real counters', async () => {
    const { token } = await api.signUp('Profile Person');
    await api.call('POST', '/api/items', { token, body: api.book });
    const me = await api.call('GET', '/api/me', { token });
    assert.equal(me.status, 200);
    assert.equal(me.body.name, 'Profile Person');
    assert.equal(me.body.itemsAdded, 1);
    assert.equal(me.body.loansIssued, 0);
  });

  it('renames the user and validates the name', async () => {
    const { token } = await api.signUp();
    const ok = await api.call('PATCH', '/api/me', { token, body: { name: 'New Name' } });
    assert.equal(ok.body.name, 'New Name');
    const bad = await api.call('PATCH', '/api/me', { token, body: { name: ' ' } });
    assert.equal(bad.status, 400);
  });

  it('protects /me: no token is 401, a broken token says the session expired', async () => {
    assert.equal((await api.call('GET', '/api/me')).status, 401);
    const broken = await api.call('GET', '/api/me', { token: 'not-a-real-token' });
    assert.equal(broken.status, 401);
    assert.equal(broken.body.error, 'session_expired');
  });

  it('logout invalidates the token', async () => {
    const { token } = await api.signUp();
    assert.equal((await api.call('GET', '/api/me', { token })).status, 200);
    assert.equal((await api.call('POST', '/api/auth/logout', { token })).status, 204);
    assert.equal((await api.call('GET', '/api/me', { token })).status, 401);
  });

  it('sessions expire after 30 days', async () => {
    const { token } = await api.signUp();
    api.clock.now += 31 * 24 * 60 * 60 * 1000;
    const res = await api.call('GET', '/api/me', { token });
    assert.equal(res.status, 401);
    assert.equal(res.body.error, 'session_expired');
  });

  it('returns JSON errors for broken JSON, unknown routes and wrong methods', async () => {
    const broken = await fetch(`${api.base}/api/auth/login`, { method: 'POST', body: '{not json' });
    assert.equal(broken.status, 400);
    assert.equal((await broken.json()).error, 'invalid_json');
    assert.equal((await api.call('GET', '/api/nope')).status, 404);
    assert.equal((await api.call('DELETE', '/api/auth/login')).status, 405);
  });
});
