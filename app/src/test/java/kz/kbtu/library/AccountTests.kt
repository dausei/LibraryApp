package kz.kbtu.library

import kz.kbtu.library.data.auth.SessionManager
import kz.kbtu.library.data.auth.SessionStorage
import kz.kbtu.library.data.auth.StoredSession
import kz.kbtu.library.model.AuthState
import kz.kbtu.library.model.UserProfile
import kz.kbtu.library.ui.viewmodel.AuthValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthValidatorTest {
    @Test
    fun `names need 2 to 40 characters`() {
        assertNotNull(AuthValidator.name(""))
        assertNotNull(AuthValidator.name(" a "))
        assertNull(AuthValidator.name("Al"))
        assertNotNull(AuthValidator.name("x".repeat(41)))
    }

    @Test
    fun `emails must look like emails`() {
        listOf("", "plain", "a@b", "a b@c.com", "@c.com").forEach { assertNotNull(it, AuthValidator.email(it)) }
        listOf("a@b.kz", " user.name+tag@example.com ").forEach { assertNull(it, AuthValidator.email(it)) }
    }

    @Test
    fun `a new password needs 8 characters with a letter and a digit`() {
        assertNotNull(AuthValidator.newPassword("short1"))
        assertNotNull(AuthValidator.newPassword("onlyletters"))
        assertNotNull(AuthValidator.newPassword("12345678"))
        assertNotNull(AuthValidator.newPassword("a1".repeat(40)))
        assertNull(AuthValidator.newPassword("goodpass1"))
    }

    @Test
    fun `the repeated password must match`() {
        assertNull(AuthValidator.confirmation("abc12345", "abc12345"))
        assertNotNull(AuthValidator.confirmation("abc12345", "abc12346"))
    }
}

private class MemoryStorage(var saved: StoredSession? = null) : SessionStorage {
    override fun load() = saved
    override fun save(session: StoredSession) { saved = session }
    override fun clear() { saved = null }
}

class SessionManagerTest {
    private val user = UserProfile(id = 5, name = "Alex", email = "alex@example.com", createdAt = 1L)

    @Test
    fun `without a stored session the user is a guest`() {
        val session = SessionManager(MemoryStorage())

        assertEquals(AuthState.Guest, session.state.value)
        assertNull(session.token)
    }

    @Test
    fun `signing in stores the session and a new manager restores it - this is what survives a restart`() {
        val storage = MemoryStorage()
        SessionManager(storage).signIn("token-1", user)

        val afterRestart = SessionManager(storage)

        val state = afterRestart.state.value as AuthState.SignedIn
        assertEquals("Alex", state.user.name)
        assertEquals("token-1", afterRestart.token)
    }

    @Test
    fun `signing out forgets everything`() {
        val storage = MemoryStorage()
        val session = SessionManager(storage)
        session.signIn("token-1", user)

        session.signOut()

        assertEquals(AuthState.Guest, session.state.value)
        assertNull(session.token)
        assertNull(storage.saved)
        assertEquals(AuthState.Guest, SessionManager(storage).state.value)
    }

    @Test
    fun `only the current token counts as current`() {
        val session = SessionManager(MemoryStorage())
        session.signIn("new", user)

        assertTrue(session.isCurrent("new"))
        assertFalse(session.isCurrent("old"))
    }

    @Test
    fun `a renamed user is kept in the stored session`() {
        val storage = MemoryStorage()
        val session = SessionManager(storage)
        session.signIn("t", user)

        session.updateUser(user.copy(name = "Alexander"))

        assertEquals("Alexander", storage.saved?.name)
        assertEquals("t", storage.saved?.token)
    }
}
