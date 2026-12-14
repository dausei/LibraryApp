# Library Manager backend

REST API for the Android app. Node.js only, **no `npm install` needed** (built-in `node:http`,
`node:sqlite`, `node:crypto`). Requires Node.js 22.13 or newer.

```bash
cd backend
npm start                 # http://localhost:3000, database in backend/data/library.db
npm test                  # 41 tests (accounts, sessions, lending rules, ETag, favorites)
PORT=4000 DB_PATH=/tmp/my.db npm start     # other port / database file
```

The database starts **empty**: there is no demo data and no demo account. Create an account in the app.
To fill the catalog with real books from Open Library (needs an account that you created):

```bash
LIBRARY_EMAIL=you@example.com LIBRARY_PASSWORD=... npm run import-books -- "science fiction" 15
```

## Endpoints

`Authorization: Bearer <token>` is required where "auth" is written. Errors are JSON:
`{ "error": "unpaid_fines", "message": "...", ...details }`.

| Method and path | Auth | What it does |
|---|---|---|
| `POST /api/auth/register` `{name,email,password}` | | Creates an account, returns `{token,user}` (201) |
| `POST /api/auth/login` `{email,password}` | | Returns `{token,user}`; 401 wrong data, 429 after 5 failures (10 min lock) |
| `POST /api/auth/logout` | yes | Deletes the session on the server |
| `GET /api/me`, `PATCH /api/me` `{name}` | yes | Profile with counters (items added, loans issued, saved items) |
| `GET /api/library` | optional | Whole library in one answer, supports `ETag` / `If-None-Match` (304). A guest gets items and who-is-out only; a signed-in user also gets members and the loan history |
| `POST/PUT/DELETE /api/items[/:id]` | yes | Catalog CRUD with validation (400 + field messages) |
| `POST/PUT/DELETE /api/members[/:id]`, `POST /api/members/:id/pay-fines` | yes | Readers and fines |
| `POST /api/loans`, `POST /api/loans/:id/renew`, `POST /api/items/:id/return` | yes | Lending rules: 3 items per member, 21/7/3 day loans, renewals, late fines |
| `POST /api/reservations`, `DELETE /api/reservations/:id` | yes | Reservation queue (an item is kept 2 days for the first in the queue) |
| `GET /api/me/favorites`, `PUT/DELETE /api/me/favorites/:itemId` | yes | Saved items of the account (idempotent) |

## Security notes

- Passwords: salted `scrypt`, never stored or logged in plain text.
- Session tokens: random 256 bit, only their SHA-256 is stored, expire after 30 days, logout deletes them.
- The same error for "unknown email" and "wrong password"; lock after repeated failures.
- Request size limit, all SQL is parameterised, every write endpoint needs a valid session.
- Plain HTTP is for local development only. For a public server put it behind HTTPS (a reverse proxy).
