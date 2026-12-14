import { createApp } from './app.js';

const port = Number(process.env.PORT ?? 3000);
const dbPath = process.env.DB_PATH ?? new URL('../data/library.db', import.meta.url).pathname;

const { server } = createApp({ dbPath, log: (line) => console.log(new Date().toISOString(), line) });
// 0.0.0.0: reachable from the Android emulator (10.0.2.2) and from a phone in the same Wi-Fi
server.listen(port, '0.0.0.0', () => {
  console.log(`Library API listening on http://0.0.0.0:${port}  (database: ${dbPath})`);
});
