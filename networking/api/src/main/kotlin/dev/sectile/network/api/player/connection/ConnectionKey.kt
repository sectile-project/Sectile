package dev.sectile.network.api.player.connection

/**
 * Typed attribute key for per-connection state stored on a [PlayerConnection].
 *
 * Keys use object-identity equality so distinct modules and plugins can never collide with
 * each other or with internal keys even if they share the same [name].
 */
class ConnectionKey<T : Any>(val name: String) {

    override fun toString(): String = "ConnectionKey($name)"
}
