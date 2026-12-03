package dev.sectile.network.internal.config

class NetworkConfig(
    val host: String,
    val port: Int,

    val threadCount: Int,

    val zstdCompressionLevel: Int,
    val readTimeoutSeconds: Long,
    val playTimeoutSeconds: Long,

    val reuseAddress: Boolean,

    val rateLimitBurst: Int,
    val rateLimitPacketsPerSecond: Int,

    val serverName: String,
    val motd: String,
    val maxPlayers: Int,

    val auth: AuthConfig,
) {

    val rateLimitEnabled: Boolean
        get() = rateLimitBurst > 0 && rateLimitPacketsPerSecond > 0
}
