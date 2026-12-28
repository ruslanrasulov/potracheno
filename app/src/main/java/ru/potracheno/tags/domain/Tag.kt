package ru.potracheno.tags.domain

import java.util.UUID
import java.util.Locale

data class TagId(val value: UUID = UUID.randomUUID())

enum class TagColor {
    RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE, PINK, CYAN, BROWN, GRAY, TEAL, INDIGO
}

fun String.nameKey() = trim().lowercase(Locale.ROOT)

data class Tag(val id: TagId, val name: String, val color: TagColor) {
    init { require(name.isNotBlank() && name == name.trim()) }
}
