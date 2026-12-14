import { createHash } from 'node:crypto';
import { createServer } from 'node:http';
import { AuthService } from './auth.js';
import { openDatabase } from './db.js';
import { ApiError, badRequest, notFound, unauthorized } from './errors.js';
import { LibraryService } from './library.js';

const MAX_BODY_BYTES = 100 * 1024;

// A route: HTTP method, path pattern with :params, and a handler. auth = "a signed-in user is required".
function route(method, pattern, auth, handler) {
  const names = [];
  const regex = new RegExp('^' + pattern.replace(/:(\w+)/g, (_, name) => (names.push(name), '(\\d+)')) + '$');
  return { method, regex, names, auth, handler };
}

async function readJson(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw new ApiError(413, 'too_large', 'The request is too large');
    chunks.push(chunk);
  }
  if (size === 0) return {};
  try {
    return JSON.parse(Buffer.concat(chunks).toString('utf8'));
  } catch {
    throw badRequest('invalid_json', 'The request body is not valid JSON');
  }
}

function send(res, status, body, headers = {}) {
  const text = body === undefined ? '' : JSON.stringify(body);
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', ...headers });
  res.end(text);
}

// Creates the HTTP server. Everything it needs comes from options, so tests can use an in-memory
// database and a fake clock.
export function createApp({ dbPath = ':memory:', now = Date.now, log = null } = {}) {
  const db = openDatabase(dbPath);
  const auth = new AuthService(db, now);
  const library = new LibraryService(db, now);

  const routes = [
    route('GET', '/api/health', false, () => ({ status: 200, body: { status: 'ok' } })),

    // ---- Accounts ----
    route('POST', '/api/auth/register', false, ({ body }) => ({ status: 201, body: auth.register(body) })),
    route('POST', '/api/auth/login', false, ({ body }) => ({ status: 200, body: auth.login(body) })),
    route('POST', '/api/auth/logout', true, ({ req }) => {
      auth.logout(req.headers.authorization);
      return { status: 204 };
    }),
    route('GET', '/api/me', true, ({ user }) => ({ status: 200, body: auth.profile(user.id) })),
    route('PATCH', '/api/me', true, ({ user, body }) => ({ status: 200, body: auth.rename(user.id, body.name) })),

    // ---- The library: public for guests (items and availability), complete for signed-in users ----
    route('GET', '/api/library', false, ({ user, req }) => {
      const body = library.snapshot(Boolean(user));
      // ETag: the app sends it back; if nothing changed the answer is empty ("304 Not Modified")
      const etag = `"${createHash('sha1').update(JSON.stringify(body)).digest('hex')}"`;
      const headers = { ETag: etag, 'Cache-Control': 'no-cache', Vary: 'Authorization' };
      if (req.headers['if-none-match'] === etag) return { status: 304, headers };
      return { status: 200, body, headers };
    }),

    // ---- Everything below changes the library, so it needs an account ----
    route('POST', '/api/items', true, ({ user, body }) => ({ status: 201, body: library.addItem(body, user.id) })),
    route('PUT', '/api/items/:id', true, ({ params, body }) => ({ status: 200, body: library.updateItem(params.id, body) })),
    route('DELETE', '/api/items/:id', true, ({ params }) => (library.deleteItem(params.id), { status: 204 })),
    route('POST', '/api/items/:id/return', true, ({ params }) => ({ status: 200, body: library.returnItem(params.id) })),

    route('POST', '/api/members', true, ({ body }) => ({ status: 201, body: library.addMember(body.name) })),
    route('PUT', '/api/members/:id', true, ({ params, body }) => ({ status: 200, body: library.renameMember(params.id, body.name) })),
    route('DELETE', '/api/members/:id', true, ({ params }) => (library.deleteMember(params.id), { status: 204 })),
    route('POST', '/api/members/:id/pay-fines', true, ({ params }) => ({ status: 200, body: library.payFines(params.id) })),

    route('POST', '/api/loans', true, ({ user, body }) => ({
      status: 201,
      body: library.borrow(asId(body.memberId), asId(body.itemId), user.id)
    })),
    route('POST', '/api/loans/:id/renew', true, ({ params }) => ({ status: 200, body: library.renew(params.id) })),

    route('POST', '/api/reservations', true, ({ body }) => ({
      status: 201,
      body: library.reserve(asId(body.memberId), asId(body.itemId))
    })),
    route('DELETE', '/api/reservations/:id', true, ({ params }) => (library.cancelReservation(params.id), { status: 204 })),

    // ---- Saved items of the signed-in account ----
    route('GET', '/api/me/favorites', true, ({ user }) => ({ status: 200, body: { itemIds: library.favorites(user.id) } })),
    route('PUT', '/api/me/favorites/:id', true, ({ user, params }) => (library.addFavorite(user.id, params.id), { status: 204 })),
    route('DELETE', '/api/me/favorites/:id', true, ({ user, params }) => (library.removeFavorite(user.id, params.id), { status: 204 }))
  ];

  const server = createServer(async (req, res) => {
    try {
      const path = new URL(req.url, 'http://localhost').pathname;
      // One line per request: method, path, status, milliseconds (never the body or the token)
      if (log) {
        const started = Date.now();
        res.on('finish', () => log(`${req.method} ${path} -> ${res.statusCode} (${Date.now() - started} ms)`));
      }
      const matches = routes.filter((r) => r.regex.test(path));
      if (matches.length === 0) throw notFound('not_found', 'No such endpoint');
      const found = matches.find((r) => r.method === req.method);
      if (!found) throw new ApiError(405, 'method_not_allowed', 'Method not allowed');

      const user = auth.userFromHeader(req.headers.authorization);
      // A token was sent but is not valid (expired, logged out): tell the app, so it can sign out
      if (!user && req.headers.authorization) throw unauthorized('session_expired', 'Your session has expired. Sign in again');
      if (found.auth && !user) throw unauthorized();

      const values = found.regex.exec(path).slice(1);
      const params = Object.fromEntries(found.names.map((name, i) => [name, Number(values[i])]));
      const body = ['POST', 'PUT', 'PATCH'].includes(req.method) ? await readJson(req) : {};

      const result = found.handler({ req, user, params, body });
      send(res, result.status, result.body, result.headers);
    } catch (error) {
      if (error instanceof ApiError) {
        send(res, error.status, { error: error.code, message: error.message, ...error.extra });
      } else {
        console.error(error);
        send(res, 500, { error: 'server_error', message: 'Something went wrong on the server' });
      }
    }
  });

  return { server, db, close: () => new Promise((resolve) => server.close(() => (db.close(), resolve()))) };
}

function asId(value) {
  if (!Number.isInteger(value)) throw badRequest('validation', 'memberId and itemId must be numbers');
  return value;
}
