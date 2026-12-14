// Fills an empty catalog with real books from the public Open Library API (no demo data in the repo).
//
//   LIBRARY_EMAIL=you@example.com LIBRARY_PASSWORD=... node scripts/import-openlibrary.js "science fiction" 15
//
// You need an account first: create it in the app, or with POST /api/auth/register.
const [subject = 'programming', limit = '15'] = process.argv.slice(2);
const api = process.env.LIBRARY_API ?? 'http://localhost:3000';
const { LIBRARY_EMAIL: email, LIBRARY_PASSWORD: password } = process.env;

if (!email || !password) {
  console.error('Set LIBRARY_EMAIL and LIBRARY_PASSWORD (an account you created in the app).');
  process.exit(1);
}

const login = await fetch(`${api}/api/auth/login`, {
  method: 'POST',
  headers: { 'Content-Type': 'application/json' },
  body: JSON.stringify({ email, password })
});
if (!login.ok) {
  console.error(`Sign-in failed (${login.status}).`);
  process.exit(1);
}
const { token } = await login.json();

const url = new URL('https://openlibrary.org/search.json');
url.searchParams.set('subject', subject);
url.searchParams.set('limit', limit);
url.searchParams.set('fields', 'title,author_name,first_publish_year,number_of_pages_median');
const found = await (await fetch(url, { headers: { 'User-Agent': 'LibraryManager/1.0 (student project)' } })).json();

let added = 0;
for (const doc of found.docs ?? []) {
  if (!doc.title || !doc.author_name?.[0] || !doc.first_publish_year || !(doc.number_of_pages_median > 0)) continue;
  const res = await fetch(`${api}/api/items`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body: JSON.stringify({
      type: 'BOOK',
      title: doc.title,
      year: doc.first_publish_year,
      author: doc.author_name[0],
      pages: doc.number_of_pages_median,
      genre: subject.replace(/\b\w/g, (c) => c.toUpperCase())
    })
  });
  if (res.ok) added += 1;
}
console.log(`Imported ${added} books about "${subject}".`);
