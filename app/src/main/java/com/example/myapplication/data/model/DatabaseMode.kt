package com.example.myapplication.data.model

enum class DatabaseMode(
    val label: String,
    val description: String
) {
    LOCAL(
        label = "Local Database",
        description = "Stored on this device using local SQLite (Room)"
    ),
    SUPABASE(
        label = "Supabase Cloud",
        description = "Stored in Supabase PostgreSQL with cloud synchronization"
    )
}
