import { createHash, randomBytes, scryptSync, timingSafeEqual } from 'node:crypto';
import { badRequest, conflict, unauthorized, ApiError } from './errors.js';
import { DAY_MS } from './policy.js';

const SESSION_DAYS = 30;
const MAX_FAILED_LOGINS = 5;
const LOCK_MS = 10 * 60 * 1000;
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;

// ---- Passwords: salted scrypt, never stored in plain text ----

export function hashPassword(password) {
  const salt = randomBytes(16);
  const hash = scryptSync(password, salt, 64);
  return `${salt.toString('hex')}:${hash.toString('hex')}`;
}

export function verifyPassword(password, stored) {
  const [saltHex, hashHex] = stored.split(':');
  const expected = Buffer.from(hashHex, 'hex');
  const actual = scryptSync(password, Buffer.from(saltHex, 'hex'), expected.length);
  return timingSafeEqual(actual, expected);
}

// ---- Validation (the Android app checks the same rules before sending) ----

export function validateRegistration({ name, email, password }) {
  const fields = {};
  if (typeof name !== 'string' || name.trim().length < 2 || name.trim().length > 40) {
    fields.name = 'Name must be 2 to 40 characters';
  }
  if (typeof email !== 'string' || !EMAIL.test(email.trim()) || email.length > 120) {
    fields.email = 'Enter a valid email address';
  }
  if (typeof password !== 'string' || password.length < 8 || password.length > 72 ||
      !/[A-Za-z]/.test(password) || !/\d/.test(password)) {
    fields.password = 'Password needs 8 to 72 characters, with a letter and a digit';
  }
  if (Object.keys(fields).length > 0) throw badRequest('validation', 'Please fix the highlighted fields', { fields });
  return { name: name.trim(), email: email.trim().toLowerCase(), password };
}

export const publicUser = (row) => ({ id: row.id, name: row.name, email: row.email, createdAt: row.created_at });

const hashToken = (token) => createHash('sha256').update(token).digest('hex');

// Accounts and sessions. Each login creates a random token; only its hash is stored, so a leaked
// database cannot be used to sign in, and logging out really invalidates the token.
export class AuthService {
  constructor(db, now = Date.now) {
    this.db = db;
    this.now = now;
    this.failures = new Map(); // email -> { count, lockedUntil }
  }

  register(input) {
    const { name, email, password } = validateRegistration(input ?? {});
    if (this.db.prepare('SELECT 1 FROM users WHERE email = ?').get(email)) {
      throw conflict('email_taken', 'An account with this email already exists');
    }
    const result = this.db
      .prepare('INSERT INTO users (name, email, password_hash, created_at) VALUES (?, ?, ?, ?)')
      .run(name, email, hashPassword(password), this.now());
    const user = this.db.prepare('SELECT * FROM users WHERE id = ?').get(result.lastInsertRowid);
    return { token: this.createSession(user.id), user: publicUser(user) };
  }

  login({ email, password } = {}) {
    if (typeof email !== 'string' || typeof password !== 'string' || !email || !password) {
      throw badRequest('validation', 'Enter email and password', { fields: {} });
    }
    const key = email.trim().toLowerCase();
    const failure = this.failures.get(key);
    if (failure && failure.lockedUntil > this.now()) {
      throw new ApiError(429, 'too_many_attempts', 'Too many failed attempts. Try again in a few minutes');
    }
    const user = this.db.prepare('SELECT * FROM users WHERE email = ?').get(key);
    // The same error for "no such user" and "wrong password": do not reveal which emails exist
    if (!user || !verifyPassword(password, user.password_hash)) {
      this.recordFailure(key);
      throw unauthorized('invalid_credentials', 'Wrong email or password');
    }
    this.failures.delete(key);
    return { token: this.createSession(user.id), user: publicUser(user) };
  }

  recordFailure(key) {
    const entry = this.failures.get(key) ?? { count: 0, lockedUntil: 0 };
    entry.count += 1;
    if (entry.count >= MAX_FAILED_LOGINS) {
      entry.count = 0;
      entry.lockedUntil = this.now() + LOCK_MS;
    }
    this.failures.set(key, entry);
  }

  createSession(userId) {
    const token = randomBytes(32).toString('base64url');
    const now = this.now();
    this.db
      .prepare('INSERT INTO sessions (token_hash, user_id, created_at, expires_at) VALUES (?, ?, ?, ?)')
      .run(hashToken(token), userId, now, now + SESSION_DAYS * DAY_MS);
    return token;
  }

  // The user of a "Bearer <token>" header, or null (no header, unknown or expired token)
  userFromHeader(header) {
    const match = /^Bearer (.+)$/.exec(header ?? '');
    if (!match) return null;
    const row = this.db
      .prepare(`SELECT u.*, s.expires_at FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?`)
      .get(hashToken(match[1]));
    if (!row) return null;
    if (row.expires_at < this.now()) {
      this.db.prepare('DELETE FROM sessions WHERE token_hash = ?').run(hashToken(match[1]));
      return null;
    }
    return row;
  }

  logout(header) {
    const match = /^Bearer (.+)$/.exec(header ?? '');
    if (match) this.db.prepare('DELETE FROM sessions WHERE token_hash = ?').run(hashToken(match[1]));
  }

  profile(userId) {
    const user = this.db.prepare('SELECT * FROM users WHERE id = ?').get(userId);
    const count = (sql) => this.db.prepare(sql).get(userId).n;
    return {
      ...publicUser(user),
      itemsAdded: count('SELECT COUNT(*) AS n FROM items WHERE created_by = ?'),
      loansIssued: count('SELECT COUNT(*) AS n FROM loans WHERE issued_by = ?'),
      favorites: count('SELECT COUNT(*) AS n FROM favorites WHERE user_id = ?')
    };
  }

  rename(userId, name) {
    if (typeof name !== 'string' || name.trim().length < 2 || name.trim().length > 40) {
      throw badRequest('validation', 'Please fix the highlighted fields', {
        fields: { name: 'Name must be 2 to 40 characters' }
      });
    }
    this.db.prepare('UPDATE users SET name = ? WHERE id = ?').run(name.trim(), userId);
    return this.profile(userId);
  }
}
