// The lending rules in one place (same numbers as LoanPolicy.kt in the Android app).
export const DAY_MS = 24 * 60 * 60 * 1000;
export const MAX_LOANS = 3;
export const MAX_RENEWALS = 2;
export const HOLD_DAYS = 2;
export const FINE_PER_DAY = 100; // tenge for every started day after the due date

const LOAN_DAYS = { BOOK: 21, MAGAZINE: 7, DVD: 3 };

export const loanDays = (type) => LOAN_DAYS[type];
export const dueDate = (from, days) => from + days * DAY_MS;
export const holdUntil = (from) => from + HOLD_DAYS * DAY_MS;

// A started day counts as a full day
export const daysLate = (dueAt, now) => (now <= dueAt ? 0 : Math.ceil((now - dueAt) / DAY_MS));
export const fineFor = (dueAt, returnedAt) => daysLate(dueAt, returnedAt) * FINE_PER_DAY;

// Why a loan cannot be renewed, or null if it can
export function renewBlock(loan, hasQueue, now) {
  if (now > loan.dueAt) return 'OVERDUE';
  if (loan.renewals >= MAX_RENEWALS) return 'LIMIT';
  if (hasQueue) return 'RESERVED';
  return null;
}
