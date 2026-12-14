import { transaction } from './db.js';
import { badRequest, conflict, notFound } from './errors.js';
import * as policy from './policy.js';

const MIN_YEAR = 1000;
const MAX_PAGES = 5000;
const MAX_MINUTES = 1000;
const MAX_TEXT = 120;
const TYPES = ['BOOK', 'MAGAZINE', 'DVD'];

const OPEN = ['WAITING', 'READY'];

// Database rows -> the JSON the app reads (camelCase, same names as the Kotlin DTOs)
const itemJson = (r) => ({
  id: r.id, type: r.type, title: r.title, year: r.year, author: r.author, pages: r.pages,
  genre: r.genre, issueNumber: r.issue_number, minutes: r.minutes
});
const loanJson = (r) => ({
  id: r.id, itemId: r.item_id, memberId: r.member_id, borrowedAt: r.borrowed_at, dueAt: r.due_at,
  returnedAt: r.returned_at, renewals: r.renewals, fine: r.fine, finePaid: r.fine_paid === 1
});
const reservationJson = (r) => ({
  id: r.id, itemId: r.item_id, memberId: r.member_id, createdAt: r.created_at, status: r.status,
  readyUntil: r.ready_until
});

// All lending rules. Every method that changes several rows runs in one transaction.
export class LibraryService {
  constructor(db, now = Date.now) {
    this.db = db;
    this.now = now;
  }

  get(sql, ...args) { return this.db.prepare(sql).get(...args); }
  all(sql, ...args) { return this.db.prepare(sql).all(...args); }
  run(sql, ...args) { return this.db.prepare(sql).run(...args); }

  // ---- Reading ----

  // Guests get the public part: items and which of them are out. Names and history only for signed-in users.
  snapshot(isSignedIn) {
    transaction(this.db, () => this.releaseExpiredHolds());
    const items = this.all('SELECT * FROM items ORDER BY id').map(itemJson);
    const reservations = this.all(`SELECT * FROM reservations WHERE status IN ('WAITING','READY') ORDER BY created_at, id`)
      .map(reservationJson);
    if (isSignedIn) {
      return {
        items,
        members: this.all('SELECT id, name FROM members ORDER BY id'),
        loans: this.all('SELECT * FROM loans ORDER BY id').map(loanJson),
        reservations
      };
    }
    const hide = (row) => ({ ...row, memberId: 0 });
    return {
      items,
      members: [],
      loans: this.all('SELECT * FROM loans WHERE returned_at IS NULL ORDER BY id').map(loanJson).map(hide),
      reservations: reservations.map(hide)
    };
  }

  // ---- Items ----

  validateItem(input) {
    const body = input ?? {};
    const fields = {};
    const type = body.type;
    const title = typeof body.title === 'string' ? body.title.trim() : '';
    const year = body.year;
    const currentYear = new Date(this.now()).getFullYear();

    if (!TYPES.includes(type)) fields.type = 'Unknown item type';
    if (!title || title.length > MAX_TEXT) fields.title = 'Title is required (up to 120 characters)';
    if (!Number.isInteger(year) || year < MIN_YEAR || year > currentYear) {
      fields.year = `Enter a year from ${MIN_YEAR} to ${currentYear}`;
    }
    const clean = { type, title, year, author: null, pages: null, genre: null, issue_number: null, minutes: null };
    if (type === 'BOOK') {
      const author = typeof body.author === 'string' ? body.author.trim() : '';
      if (!author || author.length > MAX_TEXT) fields.author = 'Author is required';
      if (!Number.isInteger(body.pages) || body.pages < 1 || body.pages > MAX_PAGES) fields.pages = `Enter 1 to ${MAX_PAGES}`;
      clean.author = author;
      clean.pages = body.pages;
      clean.genre = (typeof body.genre === 'string' && body.genre.trim()) ? body.genre.trim().slice(0, MAX_TEXT) : 'General';
    } else if (type === 'MAGAZINE') {
      if (!Number.isInteger(body.issueNumber) || body.issueNumber < 1) fields.issueNumber = 'Enter a number from 1';
      clean.issue_number = body.issueNumber;
    } else if (type === 'DVD') {
      if (!Number.isInteger(body.minutes) || body.minutes < 1 || body.minutes > MAX_MINUTES) {
        fields.minutes = `Enter 1 to ${MAX_MINUTES}`;
      }
      clean.minutes = body.minutes;
    }
    if (Object.keys(fields).length > 0) throw badRequest('validation', 'Please fix the highlighted fields', { fields });
    return clean;
  }

  addItem(input, userId) {
    const c = this.validateItem(input);
    const result = this.run(
      `INSERT INTO items (type, title, year, author, pages, genre, issue_number, minutes, created_by, created_at)
       VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      c.type, c.title, c.year, c.author, c.pages, c.genre, c.issue_number, c.minutes, userId, this.now()
    );
    return itemJson(this.get('SELECT * FROM items WHERE id = ?', result.lastInsertRowid));
  }

  updateItem(id, input) {
    const existing = this.get('SELECT * FROM items WHERE id = ?', id);
    if (!existing) throw notFound('item_not_found', 'No such item');
    const c = this.validateItem(input);
    if (c.type !== existing.type) throw badRequest('validation', 'The type of an item cannot be changed', { fields: { type: 'Locked' } });
    this.run(
      `UPDATE items SET title = ?, year = ?, author = ?, pages = ?, genre = ?, issue_number = ?, minutes = ? WHERE id = ?`,
      c.title, c.year, c.author, c.pages, c.genre, c.issue_number, c.minutes, id
    );
    return itemJson(this.get('SELECT * FROM items WHERE id = ?', id));
  }

  deleteItem(id) {
    transaction(this.db, () => {
      if (!this.get('SELECT 1 FROM items WHERE id = ?', id)) throw notFound('item_not_found', 'No such item');
      if (this.activeLoanOfItem(id)) throw conflict('on_loan', 'Return the item before deleting it');
      this.run('DELETE FROM items WHERE id = ?', id); // loans, reservations and favorites go with it
    });
  }

  // ---- Members ----

  cleanName(name) {
    const clean = typeof name === 'string' ? name.trim() : '';
    if (!clean) throw badRequest('empty_name', 'Enter a name first');
    if (clean.length > 40) throw badRequest('empty_name', 'The name is too long');
    return clean;
  }

  addMember(name) {
    const clean = this.cleanName(name);
    if (this.get('SELECT 1 FROM members WHERE name = ?', clean)) {
      throw conflict('duplicate', 'A member with this name already exists');
    }
    const result = this.run('INSERT INTO members (name) VALUES (?)', clean);
    return { id: Number(result.lastInsertRowid), name: clean };
  }

  renameMember(id, name) {
    const clean = this.cleanName(name);
    if (!this.get('SELECT 1 FROM members WHERE id = ?', id)) throw notFound('member_not_found', 'No such member');
    if (this.get('SELECT 1 FROM members WHERE name = ? AND id != ?', clean, id)) {
      throw conflict('duplicate', 'A member with this name already exists');
    }
    this.run('UPDATE members SET name = ? WHERE id = ?', clean, id);
    return { id, name: clean };
  }

  deleteMember(id) {
    transaction(this.db, () => {
      if (!this.get('SELECT 1 FROM members WHERE id = ?', id)) throw notFound('member_not_found', 'No such member');
      const active = this.get('SELECT COUNT(*) AS n FROM loans WHERE member_id = ? AND returned_at IS NULL', id).n;
      if (active > 0) throw conflict('has_active_loans', 'Return the borrowed items first', { count: active });
      const now = this.now();
      // Items kept for this member go to the next one in the queue
      for (const hold of this.all(`SELECT * FROM reservations WHERE member_id = ? AND status = 'READY'`, id)) {
        this.run(`UPDATE reservations SET status = 'CANCELLED', ready_until = NULL WHERE id = ?`, hold.id);
        this.promoteNext(hold.item_id, now);
      }
      this.run('DELETE FROM members WHERE id = ?', id);
    });
  }

  payFines(memberId) {
    return transaction(this.db, () => {
      if (!this.get('SELECT 1 FROM members WHERE id = ?', memberId)) throw notFound('member_not_found', 'No such member');
      const paid = this.unpaidFines(memberId);
      if (paid > 0) this.run('UPDATE loans SET fine_paid = 1 WHERE member_id = ? AND fine > 0 AND fine_paid = 0', memberId);
      return { paid };
    });
  }

  // ---- Loans ----

  activeLoanOfItem(itemId) {
    return this.get('SELECT * FROM loans WHERE item_id = ? AND returned_at IS NULL LIMIT 1', itemId);
  }

  unpaidFines(memberId) {
    return this.get('SELECT COALESCE(SUM(fine), 0) AS n FROM loans WHERE member_id = ? AND fine > 0 AND fine_paid = 0', memberId).n;
  }

  openReservations(itemId) {
    return this.all(
      `SELECT * FROM reservations WHERE item_id = ? AND status IN ('WAITING','READY') ORDER BY created_at, id`, itemId
    );
  }

  borrow(memberId, itemId, userId) {
    return transaction(this.db, () => {
      this.releaseExpiredHolds();
      const now = this.now();
      if (!this.get('SELECT 1 FROM members WHERE id = ?', memberId)) throw notFound('member_not_found', 'No such member');
      const item = this.get('SELECT * FROM items WHERE id = ?', itemId);
      if (!item) throw notFound('item_not_found', 'No such item');

      const active = this.activeLoanOfItem(itemId);
      if (active) throw conflict('already_borrowed', 'The item is already borrowed', { memberId: active.member_id });

      const queue = this.openReservations(itemId);
      const hold = queue.find((r) => r.status === 'READY');
      if (hold && hold.member_id !== memberId) {
        throw conflict('held_for_other', 'The item is kept for another member', { memberId: hold.member_id });
      }
      const fines = this.unpaidFines(memberId);
      if (fines > 0) throw conflict('unpaid_fines', 'The member has unpaid fines', { amount: fines });
      const activeCount = this.get('SELECT COUNT(*) AS n FROM loans WHERE member_id = ? AND returned_at IS NULL', memberId).n;
      if (activeCount >= policy.MAX_LOANS) {
        throw conflict('limit_reached', 'The member reached the loan limit', { limit: policy.MAX_LOANS });
      }

      const dueAt = policy.dueDate(now, policy.loanDays(item.type));
      const result = this.run(
        'INSERT INTO loans (item_id, member_id, borrowed_at, due_at, issued_by) VALUES (?, ?, ?, ?, ?)',
        itemId, memberId, now, dueAt, userId
      );
      // The member's own reservation for this item is done now
      for (const r of queue.filter((q) => q.member_id === memberId)) {
        this.run(`UPDATE reservations SET status = 'FULFILLED' WHERE id = ?`, r.id);
      }
      return loanJson(this.get('SELECT * FROM loans WHERE id = ?', result.lastInsertRowid));
    });
  }

  returnItem(itemId) {
    return transaction(this.db, () => {
      const now = this.now();
      const loan = this.activeLoanOfItem(itemId);
      if (!loan) throw conflict('not_borrowed', 'This item is not borrowed');
      this.run('UPDATE loans SET returned_at = ?, fine = ? WHERE id = ?', now, policy.fineFor(loan.due_at, now), loan.id);
      const next = this.promoteNext(itemId, now);
      return {
        loan: loanJson(this.get('SELECT * FROM loans WHERE id = ?', loan.id)),
        nextMemberId: next ? next.member_id : null
      };
    });
  }

  renew(loanId) {
    return transaction(this.db, () => {
      const now = this.now();
      const loan = this.get('SELECT * FROM loans WHERE id = ?', loanId);
      if (!loan || loan.returned_at !== null) throw notFound('loan_not_found', 'This loan is already closed');
      const item = this.get('SELECT * FROM items WHERE id = ?', loan.item_id);
      const hasQueue = this.openReservations(loan.item_id).length > 0;
      const reason = policy.renewBlock(loanJson(loan), hasQueue, now);
      if (reason) throw conflict('renew_blocked', 'The loan cannot be renewed', { reason });
      this.run(
        'UPDATE loans SET due_at = ?, renewals = renewals + 1 WHERE id = ?',
        policy.dueDate(loan.due_at, policy.loanDays(item.type)), loanId
      );
      return loanJson(this.get('SELECT * FROM loans WHERE id = ?', loanId));
    });
  }

  // ---- Reservations ----

  reserve(memberId, itemId) {
    return transaction(this.db, () => {
      this.releaseExpiredHolds();
      const now = this.now();
      if (!this.get('SELECT 1 FROM members WHERE id = ?', memberId)) throw notFound('member_not_found', 'No such member');
      if (!this.get('SELECT 1 FROM items WHERE id = ?', itemId)) throw notFound('item_not_found', 'No such item');

      const loan = this.activeLoanOfItem(itemId);
      if (loan && loan.member_id === memberId) throw conflict('already_has_it', 'The member already has this item');
      const queue = this.openReservations(itemId);
      if (queue.some((r) => r.member_id === memberId)) throw conflict('already_reserved', 'Already in the queue');
      if (!loan && queue.length === 0) throw conflict('item_available', 'The item is on the shelf, borrow it instead');

      this.run(
        `INSERT INTO reservations (item_id, member_id, created_at, status) VALUES (?, ?, ?, 'WAITING')`,
        itemId, memberId, now
      );
      return { position: queue.length + 1 };
    });
  }

  cancelReservation(id) {
    transaction(this.db, () => {
      const r = this.get('SELECT * FROM reservations WHERE id = ?', id);
      if (!r) throw notFound('reservation_not_found', 'No such reservation');
      if (!OPEN.includes(r.status)) throw conflict('reservation_closed', 'This reservation is already closed');
      this.run(`UPDATE reservations SET status = 'CANCELLED', ready_until = NULL WHERE id = ?`, id);
      if (r.status === 'READY') this.promoteNext(r.item_id, this.now()); // the hold is free: next in the queue
    });
  }

  // A ready item that nobody picked up in time goes to the next member
  releaseExpiredHolds() {
    const now = this.now();
    for (const hold of this.all(`SELECT * FROM reservations WHERE status = 'READY' AND ready_until < ?`, now)) {
      this.run(`UPDATE reservations SET status = 'CANCELLED', ready_until = NULL WHERE id = ?`, hold.id);
      this.promoteNext(hold.item_id, now);
    }
  }

  // The first waiting reservation of the item becomes READY for the hold period
  promoteNext(itemId, now) {
    const next = this.openReservations(itemId).find((r) => r.status === 'WAITING');
    if (!next) return null;
    this.run(`UPDATE reservations SET status = 'READY', ready_until = ? WHERE id = ?`, policy.holdUntil(now), next.id);
    return next;
  }

  // ---- Favorites (saved items of one account) ----

  favorites(userId) {
    return this.all('SELECT item_id FROM favorites WHERE user_id = ? ORDER BY created_at, item_id', userId).map((r) => r.item_id);
  }

  addFavorite(userId, itemId) {
    if (!this.get('SELECT 1 FROM items WHERE id = ?', itemId)) throw notFound('item_not_found', 'No such item');
    this.run('INSERT OR IGNORE INTO favorites (user_id, item_id, created_at) VALUES (?, ?, ?)', userId, itemId, this.now());
  }

  removeFavorite(userId, itemId) {
    this.run('DELETE FROM favorites WHERE user_id = ? AND item_id = ?', userId, itemId);
  }
}
