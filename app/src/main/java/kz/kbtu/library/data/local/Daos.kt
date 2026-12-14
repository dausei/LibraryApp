package kz.kbtu.library.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import kz.kbtu.library.model.FavoriteState

// DAOs: the only place where SQL is written. Functions returning Flow emit again after every change.

@Dao
interface ItemDao {
    @Query("SELECT * FROM items ORDER BY title COLLATE NOCASE")
    fun observeAll(): Flow<List<ItemEntity>>

    @Query("SELECT * FROM items WHERE id = :id")
    suspend fun find(id: Int): ItemEntity?

    @Query("SELECT id FROM items")
    suspend fun allIds(): List<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<ItemEntity>)

    @Query("DELETE FROM items")
    suspend fun deleteAll()
}

@Dao
interface MemberDao {
    @Query("SELECT * FROM members ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<MemberEntity>>

    @Query("SELECT * FROM members WHERE id = :id")
    suspend fun find(id: Int): MemberEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(members: List<MemberEntity>)

    @Query("DELETE FROM members")
    suspend fun deleteAll()
}

@Dao
interface LoanDao {
    @Query("SELECT * FROM loans ORDER BY borrowedAt DESC, id DESC")
    fun observeAll(): Flow<List<LoanEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(loans: List<LoanEntity>)

    @Query("DELETE FROM loans")
    suspend fun deleteAll()

    // Sign-out: the history of returned loans and the names behind loans are private
    @Query("DELETE FROM loans WHERE returnedAt IS NOT NULL")
    suspend fun deleteReturned()

    @Query("UPDATE loans SET memberId = 0")
    suspend fun hideMembers()
}

@Dao
interface ReservationDao {
    @Query("SELECT * FROM reservations ORDER BY createdAt, id")
    fun observeAll(): Flow<List<ReservationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(reservations: List<ReservationEntity>)

    @Query("DELETE FROM reservations")
    suspend fun deleteAll()

    @Query("UPDATE reservations SET memberId = 0")
    suspend fun hideMembers()
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT * FROM favorites")
    suspend fun getAll(): List<FavoriteEntity>

    @Query("SELECT * FROM favorites WHERE itemId = :itemId")
    suspend fun find(itemId: Int): FavoriteEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(favorite: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE itemId = :itemId")
    suspend fun delete(itemId: Int)

    @Query("UPDATE favorites SET state = :state WHERE itemId = :itemId")
    suspend fun setState(itemId: Int, state: FavoriteState)

    @Query("UPDATE favorites SET notifiedAvailable = :notified WHERE itemId = :itemId")
    suspend fun setNotified(itemId: Int, notified: Boolean)

    @Query("DELETE FROM favorites")
    suspend fun deleteAll()
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profile LIMIT 1")
    fun observe(): Flow<ProfileEntity?>

    @Query("SELECT * FROM profile LIMIT 1")
    suspend fun get(): ProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: ProfileEntity)

    @Query("DELETE FROM profile")
    suspend fun deleteAll()
}

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE scope = :scope")
    fun observe(scope: String): Flow<SyncStateEntity?>

    @Query("SELECT * FROM sync_state WHERE scope = :scope")
    suspend fun get(scope: String): SyncStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(state: SyncStateEntity)

    // The next request must download everything again (the user changed: guest <-> signed in)
    @Query("UPDATE sync_state SET etag = NULL, lastSyncedAt = 0")
    suspend fun reset()
}
