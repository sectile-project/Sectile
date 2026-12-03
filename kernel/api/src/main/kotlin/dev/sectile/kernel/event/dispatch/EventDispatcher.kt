package dev.sectile.kernel.event.dispatch

interface EventDispatcher {
    fun publish(event: Any)
}
