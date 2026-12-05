package dev.sectile.engine.api.command.argument

import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.player.Player
import dev.sectile.engine.api.world.World
import java.util.Locale
import java.util.UUID

/**
 * Positional tokens and flags of one command invocation, read with a cursor (`next*`).
 *
 * Not thread-safe: an instance belongs to a single execution.
 *
 * @param flags flag names and aliases, lowercase and without dashes (the engine normalizes them at
 *   parse time, so [hasFlag] is a set lookup).
 */
class Arguments(
    val tokens: List<String>,
    private val flags: Set<String> = emptySet(),
) {

    var index: Int = 0
        private set

    val size: Int
        get() = tokens.size

    val isEmpty: Boolean
        get() = tokens.isEmpty()

    val isNotEmpty: Boolean
        get() = tokens.isNotEmpty()

    fun hasNext(): Boolean = index < tokens.size

    fun remaining(): Int = (tokens.size - index).coerceAtLeast(0)

    fun isValidIndex(idx: Int): Boolean = idx in tokens.indices

    /** True if any of [name] or [aliases] was passed; case-insensitive, leading dashes optional. */
    fun hasFlag(name: String, vararg aliases: String): Boolean {
        if (flags.isEmpty()) return false
        if (normalizeFlag(name) in flags) return true
        for (alias in aliases) {
            if (normalizeFlag(alias) in flags) return true
        }
        return false
    }

    fun move(count: Int = 1) {
        index = (index + count).coerceIn(0, tokens.size)
    }

    fun seek(position: Int) {
        index = position.coerceIn(0, tokens.size)
    }

    fun reset() {
        index = 0
    }

    operator fun get(idx: Int): String? = tokens.getOrNull(idx)

    fun nextString(): String? = if (index < tokens.size) tokens[index++] else null

    fun nextBoolean(default: Boolean = false): Boolean = nextString()?.let(::parseBooleanToken) ?: default

    fun nextInt(): Int? = nextString()?.toIntOrNull()

    fun nextInt(default: Int): Int = nextInt() ?: default

    fun nextPositiveInt(): Int? = nextInt()?.takeIf { it > 0 }

    fun nextDouble(): Double? = nextString()?.toDoubleOrNull()?.takeIf(Double::isFinite)

    fun nextDouble(default: Double): Double = nextDouble() ?: default

    fun nextUuid(): UUID? {
        val raw = nextString() ?: return null
        return try {
            UUID.fromString(raw)
        } catch (ignored: IllegalArgumentException) {
            null
        }
    }

    fun nextPlayer(): Player? = nextString()?.let(Engine.players::byName)

    fun nextWorld(): World? = nextString()?.let(Engine.worlds::byId)

    fun <E : Enum<E>> nextEnum(enumClass: Class<E>): E? = nextString()?.let { findEnum(enumClass, it) }

    inline fun <reified E : Enum<E>> nextEnum(): E? = nextEnum(E::class.java)

    private fun parseBooleanToken(raw: String): Boolean? = when (raw.lowercase(Locale.ROOT)) {
        "true", "yes", "on", "1" -> true
        "false", "no", "off", "0" -> false
        else -> null
    }

    private fun <E : Enum<E>> findEnum(enumClass: Class<E>, raw: String): E? {
        val constants = enumClass.enumConstants ?: return null
        return constants.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }

    private fun normalizeFlag(raw: String): String = when {
        raw.startsWith("--") -> raw.substring(2)
        raw.startsWith("-") -> raw.substring(1)
        else -> raw
    }.lowercase(Locale.ROOT)
}
