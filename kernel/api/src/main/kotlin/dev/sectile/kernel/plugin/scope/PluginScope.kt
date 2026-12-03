package dev.sectile.kernel.plugin.scope

import dev.sectile.kernel.plugin.scope.provider.DependencyProvider

interface PluginScope {
    operator fun <T : Any> get(type: Class<T>): T?

    fun <T : Any> getProvider(type: Class<T>): DependencyProvider<T>?

    fun <T : Any> put(provider: DependencyProvider<T>)

    fun remove(type: Class<*>): DependencyProvider<*>?

    fun onClose(action: () -> Unit): AutoCloseable

    fun onClose(closeable: AutoCloseable): AutoCloseable = onClose { closeable.close() }
}

inline fun <reified T : Any> PluginScope.get(): T? = get(T::class.java)

inline fun <reified T : Any> PluginScope.getProvider(): DependencyProvider<T>? = getProvider(T::class.java)

inline fun <reified T : Any> PluginScope.remove(): DependencyProvider<*>? = remove(T::class.java)
