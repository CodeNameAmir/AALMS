package com.example.myapplication.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthMemoryHygieneTest {

    @Test
    fun `M-2 buffer consumes password once for matching email and wipes memory`() {
        val buffer = PendingAutoLoginBuffer()
        assertFalse(buffer.hasPassword())

        buffer.store("Alice@Example.com", "temporary-secret")
        assertTrue(buffer.hasPassword())

        val consumed = buffer.consumeForEmail("alice@example.com")
        assertEquals("temporary-secret", consumed)
        assertFalse(buffer.hasPassword())
        assertNull(buffer.consumeForEmail("alice@example.com"))
    }

    @Test
    fun `M-2 buffer rejects mismatched email and still wipes password`() {
        val buffer = PendingAutoLoginBuffer()
        buffer.store("alice@example.com", "temporary-secret")

        assertNull(buffer.consumeForEmail("bob@example.com"))
        assertFalse(buffer.hasPassword())
        assertNull(buffer.consumeForEmail("alice@example.com"))
    }

    @Test
    fun `M-2 clear wipes stored password immediately`() {
        val buffer = PendingAutoLoginBuffer()
        buffer.store("alice@example.com", "temporary-secret")
        assertTrue(buffer.hasPassword())

        buffer.clear()
        assertFalse(buffer.hasPassword())
        assertNull(buffer.consumeForEmail("alice@example.com"))
    }

    @Test
    fun `M-2 blank password is never retained`() {
        val buffer = PendingAutoLoginBuffer()
        buffer.store("alice@example.com", "")
        assertFalse(buffer.hasPassword())
        assertNull(buffer.consumeForEmail("alice@example.com"))
    }
}
