package com.example.myapplication.data.supabase

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupabaseLogServiceTest {

    @Test
    fun `formatSupabaseError translates invalid credentials cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            Invalid username or password
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("Invalid username or password"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates RATE_LIMITED`() {
        val service = SupabaseLogService()
        val raw = """
            RATE_LIMITED: Too many attempts
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("Too many requests", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates PASSWORD_CHANGE_REQUIRED`() {
        val service = SupabaseLogService()
        val raw = """
            PASSWORD_CHANGE_REQUIRED
            URL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_get_workspace")

        assertTrue(formatted.contains("Password change is required", ignoreCase = true))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates UNAUTHORIZED session expired`() {
        val service = SupabaseLogService()
        val raw = """
            UNAUTHORIZED: Session expired
            URL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace
            Headers: {apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_get_workspace")

        assertTrue(formatted.contains("Session expired or invalid", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
    }

    @Test
    fun `formatSupabaseError translates PGRST202 missing RPC`() {
        val service = SupabaseLogService()
        val raw = """
            Could not find the function public.lb_login(p_password, p_username) in the schema cache
            Code: PGRST202
            URL: https://example.supabase.co/rest/v1/rpc/lb_login
            Headers: {Authorization=[Bearer secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("lb_login"))
        assertTrue(formatted.contains("not found", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates 42501 and strips URL and Headers`() {
        val service = SupabaseLogService()
        val raw = """
            permission denied for table users
            Code: 42501
            URL: https://example.supabase.co/rest/v1/users
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_login")

        assertTrue(formatted.contains("42501"))
        assertTrue(formatted.contains("lb_login"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError strips URL and Headers on generic error`() {
        val service = SupabaseLogService()
        val raw = """
            invalid input syntax for type uuid
            URL: https://example.supabase.co/rest/v1/rpc/lb_create_log
            Headers: {Authorization=[Bearer abc]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_create_log")

        assertTrue(formatted.contains("invalid input syntax for type uuid"))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("Authorization="))
    }

    @Test
    fun `formatSupabaseError translates wrapped network and timeout exceptions cleanly`() {
        val service = SupabaseLogService()
        val wrapped = RuntimeException(
            "Request failed\nURL: https://example.supabase.co/rest/v1/rpc/lb_get_workspace",
            java.net.UnknownHostException("Unable to resolve host \"example.supabase.co\"")
        )

        val formatted = service.formatSupabaseError(wrapped, "lb_get_workspace")

        assertTrue(formatted.contains("Cannot reach Supabase server", ignoreCase = true))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates unresolved address or timeout messages`() {
        val service = SupabaseLogService()
        val timeout = RuntimeException("ConnectTimeoutException: Connection timed out after 10000 ms")

        val formatted = service.formatSupabaseError(timeout, "lb_me")

        assertTrue(formatted.contains("Cannot reach Supabase server", ignoreCase = true))
    }

    @Test
    fun `formatSupabaseError translates duplicate username errors cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            Username already exists
            Code: 23505
            URL: https://example.supabase.co/rest/v1/rpc/lb_register
            Headers: {Authorization=[Bearer secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_register")

        assertTrue(formatted.contains("already exists", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }

    @Test
    fun `formatSupabaseError translates RATE_LIMITED on lb_register cleanly`() {
        val service = SupabaseLogService()
        val raw = """
            RATE_LIMITED: Too many registration attempts. Please try again later.
            Code: P0001
            URL: https://example.supabase.co/rest/v1/rpc/lb_register
            Headers: {Authorization=[Bearer secret], apikey=[secret]}
        """.trimIndent()

        val formatted = service.formatSupabaseError(RuntimeException(raw), "lb_register")

        assertTrue(formatted.contains("Too many requests", ignoreCase = true))
        assertFalse(formatted.contains("Headers:"))
        assertFalse(formatted.contains("https://example.supabase.co"))
    }
}
