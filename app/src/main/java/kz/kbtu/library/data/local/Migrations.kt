package kz.kbtu.library.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// A migration upgrades an existing database file of an installed app to the next version without
// losing data. There is deliberately no "fallbackToDestructiveMigration": a missing migration
// must be a loud error, not silently deleted user data.
object Migrations {

    // v1 -> v2
    //  - loans and reservations lose their foreign key to members (a guest has no members table) but keep
    //    the one to items; SQLite cannot drop a foreign key, so the tables are rebuilt and the rows copied
    //  - new tables: favorites, profile, sync_state
    // The rows of version 1 stay until the first refresh from the server replaces them.
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            rebuild(
                db, "loans",
                create = "CREATE TABLE `loans_new` (`id` INTEGER NOT NULL, `itemId` INTEGER NOT NULL, " +
                    "`memberId` INTEGER NOT NULL, `borrowedAt` INTEGER NOT NULL, `dueAt` INTEGER NOT NULL, " +
                    "`returnedAt` INTEGER, `renewals` INTEGER NOT NULL, `fine` INTEGER NOT NULL, " +
                    "`finePaid` INTEGER NOT NULL, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                columns = "id, itemId, memberId, borrowedAt, dueAt, returnedAt, renewals, fine, finePaid"
            )
            rebuild(
                db, "reservations",
                create = "CREATE TABLE `reservations_new` (`id` INTEGER NOT NULL, `itemId` INTEGER NOT NULL, " +
                    "`memberId` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `status` TEXT NOT NULL, " +
                    "`readyUntil` INTEGER, PRIMARY KEY(`id`), " +
                    "FOREIGN KEY(`itemId`) REFERENCES `items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                columns = "id, itemId, memberId, createdAt, status, readyUntil"
            )

            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `favorites` (`itemId` INTEGER NOT NULL, `state` TEXT NOT NULL, " +
                    "`notifiedAvailable` INTEGER NOT NULL, PRIMARY KEY(`itemId`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `profile` (`id` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
                    "`email` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `itemsAdded` INTEGER NOT NULL, " +
                    "`loansIssued` INTEGER NOT NULL, `savedItems` INTEGER NOT NULL, `fetchedAt` INTEGER NOT NULL, " +
                    "PRIMARY KEY(`id`))"
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `sync_state` (`scope` TEXT NOT NULL, `etag` TEXT, " +
                    "`lastSyncedAt` INTEGER NOT NULL, PRIMARY KEY(`scope`))"
            )
        }

        // Create the new table, copy the rows, drop the old table, rename, restore the indexes
        private fun rebuild(db: SupportSQLiteDatabase, table: String, create: String, columns: String) {
            db.execSQL(create)
            db.execSQL("INSERT INTO `${table}_new` ($columns) SELECT $columns FROM `$table`")
            db.execSQL("DROP TABLE `$table`")
            db.execSQL("ALTER TABLE `${table}_new` RENAME TO `$table`")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_itemId` ON `$table` (`itemId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_${table}_memberId` ON `$table` (`memberId`)")
        }
    }

    val ALL = arrayOf<Migration>(MIGRATION_1_2)
}
