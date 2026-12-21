package io.github.hannapanda.exocortex.auth

import io.github.hannapanda.exocortex.TestStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStoreTest {

    private val session = StoredSession("https://exo.example.org/", "exoa_secret", "exor_secret", 42)

    @Test fun `round trips the session`() {
        val t = TestStore()
        t.store.writeSession(session)
        assertEquals(session, (t.store.readSession() as SessionStore.Read.Found).value)
    }

    @Test fun `stores no token in clear text`() {
        val t = TestStore()
        t.store.writeSession(session)
        val raw = t.values.get("session.v1")!!
        assertFalse(raw.contains("exoa_secret"))
        assertFalse(raw.contains("exor_secret"))
        assertFalse(String(java.util.Base64.getDecoder().decode(raw)).contains("exor_secret"))
    }

    @Test fun `toString hides the tokens`() {
        assertFalse(session.toString().contains("secret"))
    }

    @Test fun `reports missing`() {
        assertSame(SessionStore.Read.Missing, TestStore().store.readSession())
    }

    @Test fun `reports locked and keeps the blob`() {
        val t = TestStore()
        t.store.writeSession(session)
        t.box.locked = true
        assertSame(SessionStore.Read.Locked, t.store.readSession())
        t.box.locked = false
        assertTrue(t.store.readSession() is SessionStore.Read.Found)
    }

    @Test fun `deletes a tampered blob`() {
        val t = TestStore()
        t.store.writeSession(session)
        val bytes = java.util.Base64.getDecoder().decode(t.values.get("session.v1"))
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        t.values.put("session.v1", java.util.Base64.getEncoder().encodeToString(bytes))

        assertSame(SessionStore.Read.Unreadable, t.store.readSession())
        assertNull(t.values.get("session.v1"))
    }

    @Test fun `deletes a blob sealed with a lost key`() {
        val t = TestStore()
        t.store.writeSession(session)
        t.box.destroy()
        assertSame(SessionStore.Read.Unreadable, t.store.readSession())
    }

    @Test fun `deletes garbage`() {
        val t = TestStore()
        t.values.put("session.v1", "not base64 !!")
        assertSame(SessionStore.Read.Unreadable, t.store.readSession())
    }

    @Test fun `clearAll deletes tokens, pending sign-in and key`() {
        val t = TestStore()
        t.store.writeSession(session)
        t.store.writePending(PendingSignIn("https://exo.example.org/", "s", "v", "r:/oauth2redirect", 1))
        t.store.clearAll()
        assertSame(SessionStore.Read.Missing, t.store.readSession())
        assertSame(SessionStore.Read.Missing, t.store.readPending())
        assertEquals(1, t.box.destroyed)
    }
}
