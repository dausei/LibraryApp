package kz.kbtu.library.model

// Every possible outcome of a request to the desk. Failed = the server could not be reached or broke.

sealed class LoanResult {
    data class Success(val loan: Loan) : LoanResult()
    data class AlreadyBorrowed(val byMemberId: Int) : LoanResult()
    data class HeldForOther(val memberId: Int) : LoanResult()
    data class LimitReached(val limit: Int) : LoanResult()
    data class UnpaidFines(val amount: Int) : LoanResult()
    data object ItemNotFound : LoanResult()
    data object MemberNotFound : LoanResult()
    data class Failed(val error: DataError) : LoanResult()
}

sealed class ReturnResult {
    data class Returned(val loan: Loan, val nextReader: Member?) : ReturnResult()
    data object NotBorrowed : ReturnResult()
    data class Failed(val error: DataError) : ReturnResult()
}

sealed class RenewResult {
    data class Renewed(val loan: Loan) : RenewResult()
    data class Blocked(val reason: RenewBlock) : RenewResult()
    data object NotFound : RenewResult()
    data class Failed(val error: DataError) : RenewResult()
}

sealed class ReserveResult {
    data class Reserved(val position: Int) : ReserveResult()
    data object ItemIsAvailable : ReserveResult()
    data object AlreadyHasIt : ReserveResult()
    data object AlreadyReserved : ReserveResult()
    data object ItemNotFound : ReserveResult()
    data object MemberNotFound : ReserveResult()
    data class Failed(val error: DataError) : ReserveResult()
}

sealed class CancelResult {
    data object Cancelled : CancelResult()
    data object AlreadyClosed : CancelResult()
    data class Failed(val error: DataError) : CancelResult()
}

sealed class MemberResult {
    data class Saved(val member: Member) : MemberResult()
    data object EmptyName : MemberResult()
    data object Duplicate : MemberResult()
    data object NotFound : MemberResult()
    data class Failed(val error: DataError) : MemberResult()
}

sealed class PayFinesResult {
    data class Paid(val amount: Int) : PayFinesResult()
    data object NotFound : PayFinesResult()
    data class Failed(val error: DataError) : PayFinesResult()
}

sealed class DeleteResult {
    data object Deleted : DeleteResult()
    data class HasActiveLoans(val count: Int) : DeleteResult()
    data object OnLoan : DeleteResult()
    data object NotFound : DeleteResult()
    data class Failed(val error: DataError) : DeleteResult()
}

// Saving an item (create or edit). Invalid = the server rejected the data, with a message per field.
sealed class ItemResult {
    data class Saved(val id: Int) : ItemResult()
    data class Invalid(val fields: Map<String, String>) : ItemResult()
    data object NotFound : ItemResult()
    data class Failed(val error: DataError) : ItemResult()
}
