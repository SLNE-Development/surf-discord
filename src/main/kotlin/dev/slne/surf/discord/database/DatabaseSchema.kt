package dev.slne.surf.discord.database

private const val DATABASE_SCHEMA = "surf-discord"

fun schemedName(name: String): String = "$DATABASE_SCHEMA.$name"
