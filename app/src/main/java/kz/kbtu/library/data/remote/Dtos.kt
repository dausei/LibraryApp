package kz.kbtu.library.data.remote

import kotlinx.serialization.Serializable

// Data Transfer Objects: the JSON of the library backend, exactly as it travels over the network.
// They are NOT used by the UI or the database: mappers turn them into entities / domain models.
// Fields the server may leave out are nullable, so a missing field never crashes the app.

@Serializable
data class ItemDto(
    val id: Int,
    val type: String,
    val title: String,
    val year: Int,
    val author: String? = null,
    val pages: Int? = null,
    val genre: String? = null,
    val issueNumber: Int? = null,
    val minutes: Int? = null
)

@Serializable
data class MemberDto(val id: Int, val name: String)

@Serializable
data class LoanDto(
    val id: Int,
    val itemId: Int,
    val memberId: Int,
    val borrowedAt: Long,
    val dueAt: Long,
    val returnedAt: Long? = null,
    val renewals: Int = 0,
    val fine: Int = 0,
    val finePaid: Boolean = false
)

@Serializable
data class ReservationDto(
    val id: Int,
    val itemId: Int,
    val memberId: Int,
    val createdAt: Long,
    val status: String,
    val readyUntil: Long? = null
)

// GET /api/library: the whole desk in one request
@Serializable
data class LibraryDto(
    val items: List<ItemDto> = emptyList(),
    val members: List<MemberDto> = emptyList(),
    val loans: List<LoanDto> = emptyList(),
    val reservations: List<ReservationDto> = emptyList()
)

// ---- Accounts ----

@Serializable
data class UserDto(val id: Int, val name: String, val email: String, val createdAt: Long)

@Serializable
data class AuthResponseDto(val token: String, val user: UserDto)

@Serializable
data class ProfileDto(
    val id: Int,
    val name: String,
    val email: String,
    val createdAt: Long,
    val itemsAdded: Int = 0,
    val loansIssued: Int = 0,
    val favorites: Int = 0
)

@Serializable data class RegisterRequest(val name: String, val email: String, val password: String)
@Serializable data class LoginRequest(val email: String, val password: String)
@Serializable data class RenameRequest(val name: String)

// ---- Requests and answers of the desk ----

@Serializable
data class ItemRequest(
    val type: String,
    val title: String,
    val year: Int,
    val author: String? = null,
    val pages: Int? = null,
    val genre: String? = null,
    val issueNumber: Int? = null,
    val minutes: Int? = null
)

@Serializable data class MemberRequest(val name: String)
@Serializable data class BorrowRequest(val memberId: Int, val itemId: Int)
@Serializable data class ReserveRequest(val memberId: Int, val itemId: Int)

@Serializable data class ReturnResponseDto(val loan: LoanDto, val nextMemberId: Int? = null)
@Serializable data class PositionDto(val position: Int)
@Serializable data class PaidDto(val paid: Int)
@Serializable data class FavoritesDto(val itemIds: List<Int> = emptyList())

// The body of an error answer: { "error": "unpaid_fines", "message": "...", "amount": 300 }
@Serializable
data class ApiErrorDto(
    val error: String = "",
    val message: String = "",
    val fields: Map<String, String> = emptyMap(),
    val memberId: Int? = null,
    val amount: Int? = null,
    val limit: Int? = null,
    val count: Int? = null,
    val reason: String? = null
)
