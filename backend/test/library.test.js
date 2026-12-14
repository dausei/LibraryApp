import assert from 'node:assert/strict';
import { beforeEach, afterEach, describe, it } from 'node:test';
import { DAY_MS, startApi } from './helpers.js';

describe('library: guests and signed-in users', () => {
  let api, token;
  beforeEach(async () => { api = await startApi(); ({ token } = await api.signUp()); });
  afterEach(() => api.close());

  const addBook = async (over = {}) => (await api.call('POST', '/api/items', { token, body: { ...api.book, ...over } })).body;
  const addMember = async (name) => (await api.call('POST', '/api/members', { token, body: { name } })).body;

  it('starts empty: there is no demo data', async () => {
    const res = await api.call('GET', '/api/library');
    assert.equal(res.status, 200);
    assert.deepEqual(res.body, { items: [], members: [], loans: [], reservations: [] });
  });

  it('guests can read the catalog but cannot change anything', async () => {
    await addBook();
    const read = await api.call('GET', '/api/library');
    assert.equal(read.body.items.length, 1);
    for (const [method, path, body] of [
      ['POST', '/api/items', api.book], ['PUT', '/api/items/1', api.book], ['DELETE', '/api/items/1'],
      ['POST', '/api/members', { name: 'X' }], ['POST', '/api/loans', { memberId: 1, itemId: 1 }],
      ['POST', '/api/reservations', { memberId: 1, itemId: 1 }], ['POST', '/api/items/1/return'],
      ['GET', '/api/me/favorites'], ['PUT', '/api/me/favorites/1']
    ]) {
      const res = await api.call(method, path, { body });
      assert.equal(res.status, 401, `${method} ${path} must need an account`);
    }
  });

  it('hides people and history from guests, shows them to signed-in users', async () => {
    const book = await addBook();
    const member = await addMember('Aidar');
    await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } });
    const other = await addBook({ title: 'Second' });
    await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: other.id } });
    await api.call('POST', '/api/items/' + other.id + '/return', { token });

    const guest = (await api.call('GET', '/api/library')).body;
    assert.deepEqual(guest.members, []);
    assert.equal(guest.loans.length, 1, 'only active loans');
    assert.equal(guest.loans[0].memberId, 0);
    assert.equal(JSON.stringify(guest).includes('Aidar'), false);

    const signed = (await api.call('GET', '/api/library', { token })).body;
    assert.equal(signed.members.length, 1);
    assert.equal(signed.loans.length, 2);
    assert.equal(signed.loans.find((l) => l.itemId === book.id).memberId, member.id);
  });

  it('answers 304 when nothing changed (ETag) and 200 again after a change', async () => {
    await addBook();
    const first = await api.call('GET', '/api/library');
    const etag = first.headers.get('etag');
    assert.ok(etag);
    const same = await api.call('GET', '/api/library', { headers: { 'If-None-Match': etag } });
    assert.equal(same.status, 304);
    await addBook({ title: 'Another' });
    const changed = await api.call('GET', '/api/library', { headers: { 'If-None-Match': etag } });
    assert.equal(changed.status, 200);
    assert.equal(changed.body.items.length, 2);
  });

  describe('items', () => {
    it('creates, edits and deletes an item', async () => {
      const created = await api.call('POST', '/api/items', { token, body: api.dvd });
      assert.equal(created.status, 201);
      const edited = await api.call('PUT', `/api/items/${created.body.id}`, { token, body: { ...api.dvd, title: 'Interstellar 2', minutes: 170 } });
      assert.equal(edited.body.title, 'Interstellar 2');
      assert.equal(edited.body.minutes, 170);
      assert.equal((await api.call('DELETE', `/api/items/${created.body.id}`, { token })).status, 204);
      assert.equal((await api.call('GET', '/api/library')).body.items.length, 0);
    });

    it('validates every item type', async () => {
      const cases = [
        [{ type: 'BOOK', title: '', year: 1965, author: '', pages: 0 }, ['title', 'author', 'pages']],
        [{ type: 'BOOK', title: 'x', year: 999, author: 'a', pages: 5001 }, ['year', 'pages']],
        [{ type: 'MAGAZINE', title: 'x', year: 2000, issueNumber: 0 }, ['issueNumber']],
        [{ type: 'DVD', title: 'x', year: 2000, minutes: 1001 }, ['minutes']],
        [{ type: 'CD', title: 'x', year: 2000 }, ['type']],
        [{ type: 'BOOK', title: 'x', year: 3000, author: 'a', pages: 5 }, ['year']]
      ];
      for (const [body, expected] of cases) {
        const res = await api.call('POST', '/api/items', { token, body });
        assert.equal(res.status, 400);
        assert.deepEqual(Object.keys(res.body.fields).sort(), expected.sort());
      }
    });

    it('defaults the genre and does not change the type of an item', async () => {
      const created = (await api.call('POST', '/api/items', { token, body: { ...api.book, genre: '  ' } })).body;
      assert.equal(created.genre, 'General');
      const res = await api.call('PUT', `/api/items/${created.id}`, { token, body: api.dvd });
      assert.equal(res.status, 400);
    });

    it('cannot delete an item that is on loan', async () => {
      const book = await addBook();
      const member = await addMember('Dana');
      await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } });
      const res = await api.call('DELETE', `/api/items/${book.id}`, { token });
      assert.equal(res.status, 409);
      assert.equal(res.body.error, 'on_loan');
    });

    it('404 for an item that does not exist', async () => {
      assert.equal((await api.call('DELETE', '/api/items/99', { token })).status, 404);
      assert.equal((await api.call('PUT', '/api/items/99', { token, body: api.book })).status, 404);
    });
  });

  describe('members', () => {
    it('registers, renames and deletes members; names are unique', async () => {
      const aidar = await addMember('Aidar');
      assert.equal((await api.call('POST', '/api/members', { token, body: { name: 'aidar' } })).status, 409);
      assert.equal((await api.call('POST', '/api/members', { token, body: { name: '   ' } })).body.error, 'empty_name');
      assert.equal((await api.call('PUT', `/api/members/${aidar.id}`, { token, body: { name: 'Aidar B' } })).body.name, 'Aidar B');
      const dana = await addMember('Dana');
      assert.equal((await api.call('PUT', `/api/members/${dana.id}`, { token, body: { name: 'aidar b' } })).status, 409);
      assert.equal((await api.call('DELETE', `/api/members/${dana.id}`, { token })).status, 204);
    });

    it('cannot delete a member with borrowed items', async () => {
      const book = await addBook();
      const member = await addMember('Timur');
      await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } });
      const res = await api.call('DELETE', `/api/members/${member.id}`, { token });
      assert.equal(res.status, 409);
      assert.equal(res.body.count, 1);
    });
  });

  describe('loans', () => {
    it('borrows with the loan period of the item type', async () => {
      const member = await addMember('Aidar');
      const book = await addBook();
      const dvd = (await api.call('POST', '/api/items', { token, body: api.dvd })).body;
      const magazine = (await api.call('POST', '/api/items', { token, body: api.magazine })).body;
      const days = async (item) => {
        const res = await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: item.id } });
        assert.equal(res.status, 201);
        return (res.body.dueAt - res.body.borrowedAt) / DAY_MS;
      };
      assert.equal(await days(book), 21);
      assert.equal(await days(dvd), 3);
      assert.equal(await days(magazine), 7);
    });

    it('refuses an item that is already borrowed', async () => {
      const [a, b] = [await addMember('A'), await addMember('B')];
      const book = await addBook();
      await api.call('POST', '/api/loans', { token, body: { memberId: a.id, itemId: book.id } });
      const res = await api.call('POST', '/api/loans', { token, body: { memberId: b.id, itemId: book.id } });
      assert.equal(res.status, 409);
      assert.equal(res.body.error, 'already_borrowed');
      assert.equal(res.body.memberId, a.id);
    });

    it('limits a member to 3 items', async () => {
      const member = await addMember('Greedy');
      for (let i = 0; i < 3; i++) {
        const item = await addBook({ title: `Book ${i}` });
        assert.equal((await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: item.id } })).status, 201);
      }
      const fourth = await addBook({ title: 'Book 4' });
      const res = await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: fourth.id } });
      assert.equal(res.status, 409);
      assert.equal(res.body.error, 'limit_reached');
      assert.equal(res.body.limit, 3);
    });

    it('rejects unknown members and items, and non-numeric ids', async () => {
      const book = await addBook();
      assert.equal((await api.call('POST', '/api/loans', { token, body: { memberId: 99, itemId: book.id } })).body.error, 'member_not_found');
      const member = await addMember('M');
      assert.equal((await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: 99 } })).body.error, 'item_not_found');
      assert.equal((await api.call('POST', '/api/loans', { token, body: { memberId: 'x', itemId: 1 } })).status, 400);
    });

    it('charges a fine for every started late day and blocks borrowing until it is paid', async () => {
      const member = await addMember('Late');
      const book = await addBook();
      const other = await addBook({ title: 'Other' });
      await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } });
      api.clock.now += 21 * DAY_MS + 2.5 * DAY_MS; // 2.5 days late = 3 started days
      const returned = await api.call('POST', `/api/items/${book.id}/return`, { token });
      assert.equal(returned.status, 200);
      assert.equal(returned.body.loan.fine, 300);

      const blocked = await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: other.id } });
      assert.equal(blocked.status, 409);
      assert.equal(blocked.body.error, 'unpaid_fines');
      assert.equal(blocked.body.amount, 300);

      const paid = await api.call('POST', `/api/members/${member.id}/pay-fines`, { token });
      assert.equal(paid.body.paid, 300);
      assert.equal((await api.call('POST', '/api/members/' + member.id + '/pay-fines', { token })).body.paid, 0);
      assert.equal((await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: other.id } })).status, 201);
    });

    it('no fine when returned on the due date', async () => {
      const member = await addMember('OnTime');
      const book = await addBook();
      await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } });
      api.clock.now += 21 * DAY_MS;
      assert.equal((await api.call('POST', `/api/items/${book.id}/return`, { token })).body.loan.fine, 0);
    });

    it('returning an item that is not borrowed is a conflict', async () => {
      const book = await addBook();
      assert.equal((await api.call('POST', `/api/items/${book.id}/return`, { token })).body.error, 'not_borrowed');
    });

    it('renews twice, then stops; refuses overdue loans', async () => {
      const member = await addMember('Renewer');
      const book = await addBook();
      const loan = (await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } })).body;
      const first = await api.call('POST', `/api/loans/${loan.id}/renew`, { token });
      assert.equal(first.body.dueAt, loan.dueAt + 21 * DAY_MS);
      assert.equal((await api.call('POST', `/api/loans/${loan.id}/renew`, { token })).body.renewals, 2);
      const third = await api.call('POST', `/api/loans/${loan.id}/renew`, { token });
      assert.equal(third.status, 409);
      assert.equal(third.body.reason, 'LIMIT');

      const book2 = await addBook({ title: 'Late one' });
      const loan2 = (await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book2.id } })).body;
      api.clock.now += 22 * DAY_MS;
      assert.equal((await api.call('POST', `/api/loans/${loan2.id}/renew`, { token })).body.reason, 'OVERDUE');
    });

    it('cannot renew a loan that is already closed', async () => {
      const member = await addMember('Closed');
      const book = await addBook();
      const loan = (await api.call('POST', '/api/loans', { token, body: { memberId: member.id, itemId: book.id } })).body;
      await api.call('POST', `/api/items/${book.id}/return`, { token });
      assert.equal((await api.call('POST', `/api/loans/${loan.id}/renew`, { token })).status, 404);
    });
  });

  describe('reservation queue', () => {
    async function scenario() {
      const [holder, second, third] = [await addMember('Holder'), await addMember('Second'), await addMember('Third')];
      const book = await addBook();
      await api.call('POST', '/api/loans', { token, body: { memberId: holder.id, itemId: book.id } });
      return { holder, second, third, book };
    }
    const reserve = (m, b) => api.call('POST', '/api/reservations', { token, body: { memberId: m.id, itemId: b.id } });

    it('queues members in order and rejects duplicates and pointless reservations', async () => {
      const { holder, second, third, book } = await scenario();
      assert.equal((await reserve(second, book)).body.position, 1);
      assert.equal((await reserve(third, book)).body.position, 2);
      assert.equal((await reserve(second, book)).body.error, 'already_reserved');
      assert.equal((await reserve(holder, book)).body.error, 'already_has_it');
      const free = await addBook({ title: 'On the shelf' });
      assert.equal((await reserve(second, free)).body.error, 'item_available');
    });

    it('keeps a returned item for the first in the queue for 2 days', async () => {
      const { second, third, book } = await scenario();
      await reserve(second, book);
      await reserve(third, book);
      const returned = await api.call('POST', `/api/items/${book.id}/return`, { token });
      assert.equal(returned.body.nextMemberId, second.id);

      const lib = (await api.call('GET', '/api/library', { token })).body;
      const hold = lib.reservations.find((r) => r.memberId === second.id);
      assert.equal(hold.status, 'READY');
      assert.equal(hold.readyUntil, api.clock.now + 2 * DAY_MS);

      const blocked = await api.call('POST', '/api/loans', { token, body: { memberId: third.id, itemId: book.id } });
      assert.equal(blocked.body.error, 'held_for_other');

      const pickup = await api.call('POST', '/api/loans', { token, body: { memberId: second.id, itemId: book.id } });
      assert.equal(pickup.status, 201);
      const after = (await api.call('GET', '/api/library', { token })).body;
      assert.equal(after.reservations.some((r) => r.memberId === second.id), false, 'fulfilled reservations are closed');
      assert.equal(after.reservations.find((r) => r.memberId === third.id).status, 'WAITING');
    });

    it('passes an expired hold to the next member', async () => {
      const { second, third, book } = await scenario();
      await reserve(second, book);
      await reserve(third, book);
      await api.call('POST', `/api/items/${book.id}/return`, { token });
      api.clock.now += 3 * DAY_MS;
      const lib = (await api.call('GET', '/api/library', { token })).body;
      assert.equal(lib.reservations.some((r) => r.memberId === second.id), false);
      assert.equal(lib.reservations.find((r) => r.memberId === third.id).status, 'READY');
    });

    it('cancelling a ready reservation promotes the next one; a closed one is a conflict', async () => {
      const { second, third, book } = await scenario();
      const r2 = (await reserve(second, book));
      await reserve(third, book);
      await api.call('POST', `/api/items/${book.id}/return`, { token });
      const lib = (await api.call('GET', '/api/library', { token })).body;
      const readyId = lib.reservations.find((r) => r.status === 'READY').id;
      assert.equal((await api.call('DELETE', `/api/reservations/${readyId}`, { token })).status, 204);
      const after = (await api.call('GET', '/api/library', { token })).body;
      assert.equal(after.reservations.find((r) => r.memberId === third.id).status, 'READY');
      assert.equal((await api.call('DELETE', `/api/reservations/${readyId}`, { token })).body.error, 'reservation_closed');
      assert.ok(r2);
    });

    it('does not allow renewing an item somebody is waiting for', async () => {
      const { holder, second, book } = await scenario();
      await reserve(second, book);
      const loanId = (await api.call('GET', '/api/library', { token })).body.loans.find((l) => l.memberId === holder.id).id;
      assert.equal((await api.call('POST', `/api/loans/${loanId}/renew`, { token })).body.reason, 'RESERVED');
    });

    it('deleting a member who holds a ready item promotes the next member', async () => {
      const { second, third, book } = await scenario();
      await reserve(second, book);
      await reserve(third, book);
      await api.call('POST', `/api/items/${book.id}/return`, { token });
      assert.equal((await api.call('DELETE', `/api/members/${second.id}`, { token })).status, 204);
      const lib = (await api.call('GET', '/api/library', { token })).body;
      assert.equal(lib.reservations.find((r) => r.memberId === third.id).status, 'READY');
    });
  });

  describe('favorites', () => {
    it('stores saved items per account, idempotently', async () => {
      const book = await addBook();
      assert.equal((await api.call('PUT', `/api/me/favorites/${book.id}`, { token })).status, 204);
      assert.equal((await api.call('PUT', `/api/me/favorites/${book.id}`, { token })).status, 204);
      assert.deepEqual((await api.call('GET', '/api/me/favorites', { token })).body.itemIds, [book.id]);

      const other = await api.signUp('Other');
      assert.deepEqual((await api.call('GET', '/api/me/favorites', { token: other.token })).body.itemIds, []);

      assert.equal((await api.call('DELETE', `/api/me/favorites/${book.id}`, { token })).status, 204);
      assert.equal((await api.call('DELETE', `/api/me/favorites/${book.id}`, { token })).status, 204);
      assert.deepEqual((await api.call('GET', '/api/me/favorites', { token })).body.itemIds, []);
    });

    it('404 when the item does not exist; the favorite disappears with a deleted item', async () => {
      assert.equal((await api.call('PUT', '/api/me/favorites/99', { token })).status, 404);
      const book = await addBook();
      await api.call('PUT', `/api/me/favorites/${book.id}`, { token });
      await api.call('DELETE', `/api/items/${book.id}`, { token });
      assert.deepEqual((await api.call('GET', '/api/me/favorites', { token })).body.itemIds, []);
    });
  });
});
