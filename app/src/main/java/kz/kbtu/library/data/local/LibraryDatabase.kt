package kz.kbtu.library.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

// Version 1: local-only library (items, members, loans, reservations) with built-in sample data.
// Version 2: the library lives on the server and these tables are its cache; adds favorites, profile
//            and sync_state. See Migrations.kt.
@Database(
    entities = [
        ItemEntity::class, MemberEntity::class, LoanEntity::class, ReservationEntity::class,
        FavoriteEntity::class, ProfileEntity::class, SyncStateEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class LibraryDatabase : RoomDatabase() {
    abstract fun itemDao(): ItemDao
    abstract fun memberDao(): MemberDao
    abstract fun loanDao(): LoanDao
    abstract fun reservationDao(): ReservationDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun profileDao(): ProfileDao
    abstract fun syncStateDao(): SyncStateDao

    companion object {
        const val NAME = "library.db"

        fun create(context: Context): LibraryDatabase =
            Room.databaseBuilder(context, LibraryDatabase::class.java, NAME)
                .addMigrations(*Migrations.ALL)
                .build()
    }
}
