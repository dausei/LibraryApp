package kz.kbtu.library.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kz.kbtu.library.model.FavoriteState
import kz.kbtu.library.model.ItemType
import kz.kbtu.library.model.ReservationStatus

// Database rows. The library tables are a CACHE of the server: ids are the server's ids
// (not generated here) and the rows are replaced as a whole on every refresh.

// One table for all item types: columns that do not apply to a type stay null
@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey val id: Int,
    val type: ItemType,
    val title: String,
    val year: Int,
    val author: String? = null,
    val pages: Int? = null,
    val genre: String? = null,
    val issueNumber: Int? = null,
    val minutes: Int? = null
)

@Entity(tableName = "members")
data class MemberEntity(
    @PrimaryKey val id: Int,
    val name: String
)

// Relationship: a loan belongs to an item (deleting the item removes its loans).
// No foreign key to members: a guest receives loans without the members table (names are private).
@Entity(
    tableName = "loans",
    foreignKeys = [ForeignKey(ItemEntity::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId"), Index("memberId")]
)
data class LoanEntity(
    @PrimaryKey val id: Int,
    val itemId: Int,
    val memberId: Int,
    val borrowedAt: Long,
    val dueAt: Long,
    val returnedAt: Long? = null,
    val renewals: Int = 0,
    val fine: Int = 0,
    val finePaid: Boolean = false
)

@Entity(
    tableName = "reservations",
    foreignKeys = [ForeignKey(ItemEntity::class, parentColumns = ["id"], childColumns = ["itemId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("itemId"), Index("memberId")]
)
data class ReservationEntity(
    @PrimaryKey val id: Int,
    val itemId: Int,
    val memberId: Int,
    val createdAt: Long,
    val status: ReservationStatus,
    val readyUntil: Long? = null
)

// Saved items. This is NOT a cache: it is data created on the phone (also offline), so it carries
// its own sync state. notifiedAvailable remembers that we already told the user "it is back".
@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val itemId: Int,
    val state: FavoriteState,
    val notifiedAvailable: Boolean = false
)

// The signed-in user as the server described them last time (shown offline)
@Entity(tableName = "profile")
data class ProfileEntity(
    @PrimaryKey val id: Int,
    val name: String,
    val email: String,
    val createdAt: Long,
    val itemsAdded: Int,
    val loansIssued: Int,
    val savedItems: Int,
    val fetchedAt: Long
)

// When a scope (for example "library") was last confirmed by the server, and its ETag
@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val scope: String,
    val etag: String? = null,
    val lastSyncedAt: Long = 0L
)
