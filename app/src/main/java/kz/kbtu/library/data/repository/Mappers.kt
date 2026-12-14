package kz.kbtu.library.data.repository

import kz.kbtu.library.data.local.ItemEntity
import kz.kbtu.library.data.local.LoanEntity
import kz.kbtu.library.data.local.MemberEntity
import kz.kbtu.library.data.local.ProfileEntity
import kz.kbtu.library.data.local.ReservationEntity
import kz.kbtu.library.data.remote.ItemDto
import kz.kbtu.library.data.remote.ItemRequest
import kz.kbtu.library.data.remote.LoanDto
import kz.kbtu.library.data.remote.MemberDto
import kz.kbtu.library.data.remote.ProfileDto
import kz.kbtu.library.data.remote.ReservationDto
import kz.kbtu.library.data.remote.UserDto
import kz.kbtu.library.model.Book
import kz.kbtu.library.model.Dvd
import kz.kbtu.library.model.ItemType
import kz.kbtu.library.model.LibraryItem
import kz.kbtu.library.model.Loan
import kz.kbtu.library.model.Magazine
import kz.kbtu.library.model.Member
import kz.kbtu.library.model.NewItemData
import kz.kbtu.library.model.Reservation
import kz.kbtu.library.model.ReservationStatus
import kz.kbtu.library.model.UserProfile

// Three kinds of objects describe the same thing, one per layer, so a change in one layer
// (a renamed JSON field, a new column) does not leak into the others:
//   DTO (network JSON)  ->  Entity (database row)  ->  domain model (what the app logic and UI use)

// ---- DTO -> Entity (a server answer is stored in the cache) ----

// A DTO the app cannot understand (unknown type or status) is skipped instead of crashing the refresh
fun ItemDto.toEntity(): ItemEntity? {
    val itemType = ItemType.entries.firstOrNull { it.name == type } ?: return null
    return ItemEntity(id, itemType, title, year, author, pages, genre, issueNumber, minutes)
}

fun MemberDto.toEntity() = MemberEntity(id, name)

fun LoanDto.toEntity() = LoanEntity(id, itemId, memberId, borrowedAt, dueAt, returnedAt, renewals, fine, finePaid)

fun ReservationDto.toEntity(): ReservationEntity? {
    val reservationStatus = ReservationStatus.entries.firstOrNull { it.name == status } ?: return null
    return ReservationEntity(id, itemId, memberId, createdAt, reservationStatus, readyUntil)
}

fun ProfileDto.toEntity(fetchedAt: Long) =
    ProfileEntity(id, name, email, createdAt, itemsAdded, loansIssued, favorites, fetchedAt)

// ---- Entity -> domain ----

fun ItemEntity.toDomain(): LibraryItem = when (type) {
    ItemType.BOOK -> Book(id, title, year, author.orEmpty(), pages ?: 0, genre ?: "General")
    ItemType.MAGAZINE -> Magazine(id, title, year, issueNumber ?: 0)
    ItemType.DVD -> Dvd(id, title, year, minutes ?: 0)
}

fun MemberEntity.toDomain() = Member(id, name)

fun LoanEntity.toDomain() = Loan(id, itemId, memberId, borrowedAt, dueAt, returnedAt, renewals, fine, finePaid)

fun ReservationEntity.toDomain() = Reservation(id, itemId, memberId, createdAt, status, readyUntil)

fun ProfileEntity.toDomain() = UserProfile(id, name, email, createdAt, itemsAdded, loansIssued, savedItems)

// ---- DTO -> domain (answers that are shown right away and not stored) ----

fun LoanDto.toDomain() = Loan(id, itemId, memberId, borrowedAt, dueAt, returnedAt, renewals, fine, finePaid)

fun ProfileDto.toDomain() = UserProfile(id, name, email, createdAt, itemsAdded, loansIssued, favorites)

fun UserDto.toDomain() = UserProfile(id, name, email, createdAt)

// ---- Domain -> request body ----

fun NewItemData.toRequest(): ItemRequest = when (this) {
    is NewItemData.NewBook -> ItemRequest("BOOK", title, year, author = author, pages = pages, genre = genre)
    is NewItemData.NewMagazine -> ItemRequest("MAGAZINE", title, year, issueNumber = issueNumber)
    is NewItemData.NewDvd -> ItemRequest("DVD", title, year, minutes = minutesLong)
}

// The form data of an existing item, used to fill the edit form
fun LibraryItem.toNewItemData(): NewItemData = when (this) {
    is Book -> NewItemData.NewBook(title, year, author, pages, genre)
    is Magazine -> NewItemData.NewMagazine(title, year, issueNumber)
    is Dvd -> NewItemData.NewDvd(title, year, minutesLong)
    else -> error("Unknown item type")
}
