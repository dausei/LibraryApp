# Library Manager

An Android app (Kotlin, Jetpack Compose) for running a small library desk, with **its own backend**
(Node.js, in [`backend/`](backend)). Visitors browse the catalog as **guests**; librarians create an
**account** and run the desk: lend and return books, renew loans, keep a reservation queue, collect fines,
manage the catalog and the readers.

Endterm project of the Mobile Development course. It extends the midterm project (a local Room app):
the library now lives on a server, the phone keeps a Room copy, and the app works offline.

## Roles

| | Guest (no account) | Signed-in user |
|---|---|---|
| Browse, search and filter the catalog; see what is available and when it is due | yes | yes |
| Item details, statistics of the catalog | yes | yes |
| Search Open Library (free external API) | yes, read only | yes, and **add** found books to the catalog |
| Save items to a personal list (works offline) | yes, stored on the phone | yes, **synced** to the account |
| Reminders: "a saved item is back on the shelf" | yes | yes |
| Names of borrowers, readers, loan history, fines | no | yes |
| Lend, return, renew, reserve; loan desk (Loans tab) | no | yes |
| Add / edit / delete catalog items | no | yes |
| Readers (Members tab): register, rename, delete, pay fines | no | yes |
| Reminders: overdue loans, due soon, reservation ready | no | yes |
| Profile loaded from the server | no | yes |

Restricted screens show a "Sign in" invitation to a guest (`SignInRequired`), and the **server refuses**
the same requests without a valid session (401), so the protection does not depend on the UI.

## Features

- **Catalog**: books, magazines and DVDs, search, type filter, "only available", "saved only", pull to refresh.
- **Item details** with fields, availability, due date, reservation queue and all actions.
- **Create / edit form** with input filtering and validation on the phone *and* on the server.
- **Accounts**: sign up, sign in, sign out; the session is kept in `Android Keystore`-encrypted storage and
  survives app restarts; an expired session is detected (401) and the user is signed out with a message.
- **Profile** (`GET /api/me`): name, email, member since, counters computed by the server; edit the name.
- **Loan desk**: Active / Queue / History tabs, renewals, late fines (100 ₸ per started day), reservation
  queue with a 2-day hold, 3 items per member. Rules live on the server (`backend/src/library.js`).
- **Members** with loans and fines, **Statistics**, **Search online** (Open Library).
- Loading, empty, success and error states everywhere, Snackbar feedback, light/dark theme, landscape.

## Screenshots

| Guest: catalog | Guest: item details | Guest: account |
|:---:|:---:|:---:|
| <img src="screenshots/01-guest-catalog.png" width="220"> | <img src="screenshots/12-guest-item-detail.png" width="220"> | <img src="screenshots/11-guest-account.png" width="220"> |

| Sign in | Sign up | Form validation |
|:---:|:---:|:---:|
| <img src="screenshots/13-login.png" width="220"> | <img src="screenshots/14-register.png" width="220"> | <img src="screenshots/04-form-validation.png" width="220"> |

| Catalog | Item details | Offline banner |
|:---:|:---:|:---:|
| <img src="screenshots/02-catalog.png" width="220"> | <img src="screenshots/03-item-detail.png" width="220"> | <img src="screenshots/05-offline-banner.png" width="220"> |

| Loans: active | Loans: queue | Members |
|:---:|:---:|:---:|
| <img src="screenshots/06-loans-active.png" width="220"> | <img src="screenshots/07-loans-queue.png" width="220"> | <img src="screenshots/08-members.png" width="220"> |

| Statistics | Profile and notifications | Search online (Open Library) |
|:---:|:---:|:---:|
| <img src="screenshots/09-stats.png" width="220"> | <img src="screenshots/10-profile.png" width="220"> | <img src="screenshots/15-search-online.png" width="220"> |

| Add found book (pre-filled form) |
|:---:|
| <img src="screenshots/16-add-prefilled.png" width="220"> |

## Network integration

- **Own REST API** (Node.js, `backend/`) through **Retrofit + OkHttp + kotlinx.serialization**, called from
  coroutines (`suspend` functions). Endpoints are listed in [`backend/README.md`](backend/README.md).
- **Open Library** (free public API, no key) for the online book search, through a second Retrofit client.
  Only the backend client carries the session token; the third-party client never sees it.
- `ApiCaller` turns every outcome into an `ApiResult` (success / HTTP error with the server's explanation /
  no answer). Errors: no connection, timeout, server error, unreadable JSON, 401. Nothing throws into the UI.
- **Retries**: reads are retried once on a timeout or a 5xx (`retrying`); the user can retry with a button or
  pull to refresh; WorkManager retries background jobs with exponential backoff.
- **Fewer requests**: the whole library is one request with an **ETag**; "nothing changed" is a body-less
  `304`. A screen being opened refreshes only if the cache is older than 30 s.

## Offline functionality and synchronization

- **Offline access to retrieved data**: every screen reads from **Room**, never directly from the network.
  Without internet the last downloaded catalog (and, for signed-in users, loans and members) stays usable;
  a banner says "Offline. Showing saved data from ...". Everything survives app restarts.
- **Offline feature - saved items** (the heart): saving and removing work with no network, for guests and
  signed-in users. Each saved item has a sync state (`SYNCED`, `PENDING_ADD`, `PENDING_REMOVE`). A signed-in
  user's changes are pushed by a WorkManager job as soon as there is a network (also after a restart), then
  the server's list is adopted, so the list follows the account to other devices. A guest's list is handed
  to the account when they sign in.
- **Refresh**: automatic when a screen opens (if the cache is stale), manual by pull to refresh or Retry.
  A refresh replaces the cached library **in one transaction**, so a screen never sees half of the new data.
- **Room schema** (`LibraryDatabase`, version 2, exported to `app/schemas/`): `items`, `members`, `loans`,
  `reservations` (cache of the server), `favorites`, `profile`, `sync_state`. UI-driven CRUD goes to the
  server and the cache follows. `Flow` queries update the UI automatically.
- **Migration** `1 -> 2` (`Migrations.kt`) keeps the rows of version 1, rebuilds `loans` and `reservations`
  (they keep the foreign key to `items` with `ON DELETE CASCADE`, the foreign key to members is dropped because a guest has no member table) and adds the new tables. It is covered by a `MigrationTestHelper` test.
  There is no destructive fallback.

## Notifications and background tasks

- **WorkManager**, two workers (`data/sync/Workers.kt`):
  - `ReminderWorker` - periodic (every 6 h, not when the battery is low), also runs on "Check now".
    Refreshes data, then notifies about **overdue loans**, loans **due within a day**, reservations
    **ready for pickup** and **saved items that are back on the shelf**. Each event is shown once (a log of
    shown keys); an overdue loan reminds again every new day with the new fine. Without network it checks the
    cached data; on a timeout / 5xx it returns `retry()` (3 attempts), otherwise `success()`.
  - `FavoritesSyncWorker` - one-time job with the constraint `NetworkType.CONNECTED`, exponential backoff
    (30 s, 1 min, ...), gives up after 5 attempts; a signed-out user is not an error.
- **Channels**: `Due dates`, `Reservations` (high importance), `Saved items`; created at app start.
- **Permission**: `POST_NOTIFICATIONS` (Android 13+) is requested from the Account screen with an explanation;
  after a refusal the button opens the system settings. The app also has its own "Reminders" switch. A
  notification that could not be shown (no permission) is not marked as shown and appears later.
  Tapping a notification opens the Loans screen or the item.
- Android 17 only: while the backend is on a local address the app asks for `ACCESS_LOCAL_NETWORK`
  (`LocalNetworkAccess`); a public HTTPS backend needs nothing.

## Technologies

| | |
|---|---|
| Language / UI | Kotlin 2.4, Jetpack Compose (BOM 2026.09), Material 3, Navigation Compose |
| Architecture | MVVM + Repository, `ViewModel`, `StateFlow`, `collectAsStateWithLifecycle`, manual DI (`AppContainer`) |
| Local data | Room 2.8 (KSP), `Flow`, transactions, exported schema, migrations |
| Network | Retrofit 3, OkHttp 5, kotlinx.serialization, coroutines |
| Background | WorkManager 2.12, notification channels |
| Security | Android Keystore (AES-GCM) for the session token, `android:allowBackup="false"`, HTTPS-only in release |
| Backend | Node.js 22+, `node:http`, `node:sqlite`, `scrypt`, session tokens |
| Tests | JUnit 4, coroutines-test, MockWebServer, AndroidX Test, Room testing, `node:test` |

### Architecture

```
UI (Compose screens, stateless)        events (lambdas) ^ state (StateFlow<UiState>)
        |
ViewModel per screen  --  LoanActions, validators
        |
Repositories (interfaces)   Library / Auth / Favorites / BookSearch
        |                          |
Room (single source of truth)   Retrofit  --> own backend (Node.js)  /  Open Library
```

- **Three kinds of models**: DTOs (`data/remote/Dtos.kt`, network JSON), Entities (`data/local/Entities.kt`,
  database rows) and domain models (`model/`). Mappers in `data/repository/Mappers.kt`; an item the app cannot
  understand is skipped instead of crashing a refresh.
- **Lending rules** are in one place per side: `LoanPolicy` (client, display/validation) and
  `backend/src/policy.js` + `library.js` (server, authoritative).
- No hardcoded demonstration data and no demo accounts: the database starts empty, everyone registers.

## Installation and configuration

Requirements: Android Studio (2026.1+), JDK 17+, Node.js 22.13+, an emulator (API 26+) or a phone.

1. **Start the backend**
   ```bash
   cd backend
   npm start          # listens on http://0.0.0.0:3000
   ```
2. **Point the app to it** (optional, the default fits the emulator). In `local.properties` (not committed):
   ```properties
   api.baseUrl=http://10.0.2.2:3000/        # Android emulator -> your computer (default)
   api.baseUrl=http://192.168.1.20:3000/    # real phone in the same Wi-Fi: your computer's address
   ```
3. **Run the app**: open the project in Android Studio and press Run, or
   `./gradlew installDebug` and `adb shell am start -n kz.kbtu.library/.MainActivity`.
   On Android 17 allow the "nearby devices / local network" question once.
4. Open **Account -> Create an account**, then add items (**Catalog -> Add item**, or **Find books online**).

Debug builds allow plain HTTP for a local backend (`src/debug`); release builds use HTTPS only.
No secrets are stored in the repository: tokens exist only on the server (hashed) and on the phone (encrypted).

### Tests

```bash
cd backend && npm test                  # 41 server tests
./gradlew testDebugUnitTest             # 116 JVM tests (ViewModels, validators, reminders, network via MockWebServer)
./gradlew connectedDebugAndroidTest     # 27 tests on an emulator: Room, migration, repositories, sync, auth
```

## Project structure

```
backend/                          Node.js API: src/ (app, auth, library rules, db), test/, scripts/
app/src/main/java/kz/kbtu/library/
├── data/
│   ├── local/                    Room: entities, DAOs, database, Migrations
│   ├── remote/                   Retrofit API, DTOs, ApiCaller/ApiResult, AuthInterceptor, retry
│   ├── auth/                     SessionManager, encrypted storage (Keystore)
│   ├── repository/               Library, Auth, Favorites, Open Library repositories + mappers
│   └── sync/                     WorkManager workers and scheduler
├── notifications/                channels, permission check, ReminderChecker (rules), log, settings
├── model/                        domain models and result types
└── ui/                           screens, components, dialogs, navigation, theme, ViewModels
app/schemas/                      exported Room schemas (1.json, 2.json)
```
