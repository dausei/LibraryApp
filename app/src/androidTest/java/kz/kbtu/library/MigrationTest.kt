package kz.kbtu.library

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import kz.kbtu.library.data.local.LibraryDatabase
import kz.kbtu.library.data.local.Migrations
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

// Opens a database file as version 1 (the schema that real users of the first release have),
// fills it, migrates to version 2 and checks the data and the structure
@RunWith(AndroidJUnit4::class)
class MigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), LibraryDatabase::class.java)

    @Test
    fun migrate1To2KeepsTheRowsAndRemovesTheForeignKeys() {
        helper.createDatabase(NAME, 1).apply {
            execSQL("INSERT INTO items (id, type, title, year, author, pages, genre) VALUES (1, 'BOOK', 'Dune', 1965, 'Frank Herbert', 612, 'Sci-Fi')")
            execSQL("INSERT INTO members (id, name) VALUES (7, 'Aidar')")
            execSQL("INSERT INTO loans (id, itemId, memberId, borrowedAt, dueAt, returnedAt, renewals, fine, finePaid) VALUES (3, 1, 7, 100, 200, NULL, 1, 0, 0)")
            execSQL("INSERT INTO reservations (id, itemId, memberId, createdAt, status, readyUntil) VALUES (4, 1, 7, 150, 'WAITING', NULL)")
            close()
        }

        // runMigrationsAndValidate compares the result with schemas/.../2.json: any difference fails the test
        val db = helper.runMigrationsAndValidate(NAME, 2, true, Migrations.MIGRATION_1_2)

        db.query("SELECT title, author FROM items WHERE id = 1").use {
            it.moveToFirst()
            assertEquals("Dune", it.getString(0))
            assertEquals("Frank Herbert", it.getString(1))
        }
        db.query("SELECT memberId, renewals FROM loans WHERE id = 3").use {
            it.moveToFirst()
            assertEquals(7, it.getInt(0))
            assertEquals(1, it.getInt(1))
        }
        db.query("SELECT status FROM reservations WHERE id = 4").use {
            it.moveToFirst()
            assertEquals("WAITING", it.getString(0))
        }

        // Without the foreign key a loan may point to a member that is not in the table (a guest has no members)
        db.execSQL("INSERT INTO loans (id, itemId, memberId, borrowedAt, dueAt, renewals, fine, finePaid) VALUES (9, 1, 0, 1, 2, 0, 0, 0)")

        // The new tables exist and are empty
        listOf("favorites", "profile", "sync_state").forEach { table ->
            db.query("SELECT COUNT(*) FROM $table").use {
                it.moveToFirst()
                assertEquals(table, 0, it.getInt(0))
            }
        }
    }

    @Test
    fun theMigratedDatabaseOpensWithRoomAndWorks() {
        helper.createDatabase(NAME, 1).apply {
            execSQL("INSERT INTO items (id, type, title, year, author, pages, genre) VALUES (1, 'BOOK', 'Dune', 1965, 'Frank Herbert', 612, 'Sci-Fi')")
            close()
        }

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val room = Room.databaseBuilder(context, LibraryDatabase::class.java, NAME)
            .addMigrations(*Migrations.ALL)
            .build()
        try {
            kotlinx.coroutines.runBlocking {
                assertEquals("Dune", room.itemDao().find(1)?.title)
            }
        } finally {
            room.close()
            context.deleteDatabase(NAME)
        }
    }

    private companion object {
        const val NAME = "migration-test.db"
    }
}
