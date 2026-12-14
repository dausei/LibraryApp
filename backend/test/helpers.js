import { createApp } from '../src/app.js';
import { DAY_MS } from '../src/policy.js';

export { DAY_MS };

// Starts the API on a free port with an in-memory database and a clock the test can move
export async function startApi() {
  const clock = { now: Date.UTC(2026, 5, 1, 10, 0, 0) };
  const app = createApp({ dbPath: ':memory:', now: () => clock.now });
  await new Promise((resolve) => app.server.listen(0, '127.0.0.1', resolve));
  const base = `http://127.0.0.1:${app.server.address().port}`;

  async function call(method, path, { token, body, headers = {} } = {}) {
    const res = await fetch(base + path, {
      method,
      headers: {
        ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...headers
      },
      body: body !== undefined ? JSON.stringify(body) : undefined
    });
    const text = await res.text();
    return { status: res.status, headers: res.headers, body: text ? JSON.parse(text) : null };
  }

  // Creates a fresh account and returns its token
  let counter = 0;
  async function signUp(name = 'Tester') {
    counter += 1;
    const res = await call('POST', '/api/auth/register', {
      body: { name, email: `user${counter}@example.com`, password: 'password1' }
    });
    return { token: res.body.token, user: res.body.user };
  }

  const book = { type: 'BOOK', title: 'Dune', year: 1965, author: 'Frank Herbert', pages: 612, genre: 'Sci-Fi' };
  const dvd = { type: 'DVD', title: 'Interstellar', year: 2014, minutes: 169 };
  const magazine = { type: 'MAGAZINE', title: 'Wired', year: 2024, issueNumber: 11 };

  return { base, call, signUp, clock, book, dvd, magazine, close: app.close, db: app.db };
}
