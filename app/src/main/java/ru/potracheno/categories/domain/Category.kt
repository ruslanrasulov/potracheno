package ru.potracheno.categories.domain

import java.util.UUID
import java.util.Locale

data class CategoryId(val value: UUID = UUID.randomUUID())

enum class CategoryColor {
    RED, ORANGE, YELLOW, GREEN, BLUE, PURPLE, PINK, CYAN, BROWN, GRAY, TEAL, INDIGO
}

fun String.nameKey() = trim().lowercase(Locale.ROOT)

data class Category(val id: CategoryId, val name: String, val color: CategoryColor) {
    init { require(name.isNotBlank() && name == name.trim()) }
}
