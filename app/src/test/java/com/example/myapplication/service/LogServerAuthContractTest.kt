package com.example.myapplication.service

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogServerAuthContractTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `ConfigResponse exposes postgres_connected flag`() {
        val raw = json.encodeToString(ConfigResponse(postgres_connected = true))
        val obj = json.parseToJsonElement(raw).jsonObject

        assertTrue(obj["postgres_connected"]!!.jsonPrimitive.boolean)
    }

    @Test
    fun `WebSignupResponse indicates auto_logged_in for local signup`() {
        val localRaw = json.encodeToString(
            WebSignupResponse(
                ok = true,
                auto_logged_in = true,
                username = "localuser",
                message = "Account created and signed in."
            )
        )
        val localObj = json.parseToJsonElement(localRaw).jsonObject
        assertTrue(localObj["ok"]!!.jsonPrimitive.boolean)
        assertTrue(localObj["auto_logged_in"]!!.jsonPrimitive.boolean)
        assertEquals("localuser", localObj["username"]!!.jsonPrimitive.content)
    }
}
