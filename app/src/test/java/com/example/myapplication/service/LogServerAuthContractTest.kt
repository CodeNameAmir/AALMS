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
        assertTrue(localObj["ok"]!!.jsonPrimitive.boolean)
        assertTrue(localObj["auto_logged_in"]!!.jsonPrimitive.boolean)
        assertEquals("localuser", localObj["username"]!!.jsonPrimitive.content)
    }

    @Test
    fun `BootstrapResponse and StatsApiResponse expose web UI fields`() {
        val boot = BootstrapResponse(
            user = BootstrapUserResponse(username = "amir", dialect = "postgres", must_change_password = false),
            storage_label = "Supabase Postgres",
            categories = listOf(
                CategoryApiResponse(
                    id = "c1",
                    user_id = "u1",
                    name = "Deploy",
                    color = "#10b981",
                    created_at = "2026-07-04T10:00:00.000Z",
                    log_count = 4
                )
            ),
            tags = listOf(TagApiResponse(id = "t1", name = "prod", color = "#3b82f6", log_count = 3)),
            logs = emptyList(),
            total = 4,
            stats = BootstrapStatsResponse(
                total_logs = 4,
                pinned_logs = 1,
                total_categories = 1,
                active_tags = 1
            )
        )
        val bootObj = json.parseToJsonElement(json.encodeToString(boot)).jsonObject
        assertEquals("Supabase Postgres", bootObj["storage_label"]!!.jsonPrimitive.content)
        assertEquals(4, bootObj["total"]!!.jsonPrimitive.content.toInt())

        val stats = StatsApiResponse(
            total_logs = 4,
            total_categories = 1,
            total_tags = 2,
            active_days = 1,
            pinned_logs = 1,
            active_tags = 1,
            by_tag = emptyList(),
            by_category = emptyList(),
            by_day = emptyList()
        )
        val statsObj = json.parseToJsonElement(json.encodeToString(stats)).jsonObject
        assertEquals("1", statsObj["active_tags"]!!.jsonPrimitive.content)
    }

    @Test
    fun `LogCreateRequest and BulkLogRequest deserialize index html payloads`() {
        val createPayload = """{"message":"Deployed","category_id":"c1","pinned":true,"tags":["prod","nginx"]}"""
        val createReq = json.decodeFromString<LogCreateRequest>(createPayload)
        assertEquals("Deployed", createReq.message)
        assertEquals(listOf("prod", "nginx"), createReq.tags)

        val bulkPayload = """{"ids":["l1","l2"],"action":"add_tag","tag":"urgent"}"""
        val bulkReq = json.decodeFromString<BulkLogRequest>(bulkPayload)
        assertEquals("add_tag", bulkReq.action)
        assertEquals("urgent", bulkReq.tag)
        assertEquals(listOf("l1", "l2"), bulkReq.ids)
    }

    @Test
    fun `ImportResponse includes skipped preview and errors`() {
        val resp = ImportResponse(
            imported = 3,
            skipped = 18,
            failed = 0,
            total = 21,
            categories = listOf("API"),
            tags = listOf("prod"),
            preview = listOf(
                ImportPreviewItem(
                    message = "New log",
                    category_name = "API",
                    tags = listOf(ImportPreviewTag("prod"))
                )
            ),
            errors = emptyList()
        )
        val obj = json.parseToJsonElement(json.encodeToString(resp)).jsonObject
        assertEquals("18", obj["skipped"]!!.jsonPrimitive.content)
        assertEquals("21", obj["total"]!!.jsonPrimitive.content)
        assertTrue(obj.containsKey("preview"))
        assertTrue(obj.containsKey("errors"))
    }
}
