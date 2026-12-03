package dev.sectile.boot.network

import dev.sectile.kernel.Kernel
import dev.sectile.kernel.config.ConfigSection
import dev.sectile.kernel.config.ConfigService
import dev.sectile.kernel.logger.Logger
import dev.sectile.network.internal.NetworkInternal
import dev.sectile.network.internal.config.AuthConfig
import dev.sectile.network.internal.config.NetworkConfig
import dev.sectile.sdk.bundled.config.json.JsonConfigService
import dev.sectile.sdk.util.parseHumanDuration
import java.util.Random
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

fun loadNetwork(configService: ConfigService, logger: Logger) {
    val config = configService.createIfAbsentAndLoad("network")

    val rateLimitSection = config.getSection("rate-limit")
    val authSection = config.getSection("auth")

    val host = config.getString("host", "0.0.0.0")
    val port = config.getInt("port", 5520)
    val threadCount = config.getInt("threads-to-use", 0)
    val readTimeoutSeconds = parseHumanDuration(config.getString("read-timeout"), scale = TimeUnit.MILLISECONDS, default = 30)
    val playTimeoutSeconds = parseHumanDuration(config.getString("play-timeout"), scale = TimeUnit.MILLISECONDS, default = 120)
    val compressionLevel = min(22, max(-1, config.getInt("zstd-compression-level", 3)))
    val reuseAddress = config.getBoolean("reuse-address", true)
    val rateLimitBurst = rateLimitSection.getInt("burst", 500)
    val rateLimitPacketsPerSecond = rateLimitSection.getInt("packets-per-second", 2000)
    val serverName = config.getString("server-name", "Sectile")
    val motd = config.getString("motd", "A Sectile server")
    val maxPlayers = config.getInt("max-players", 100)
    val auth = loadAuth(authSection, logger)

    val networkConfig = NetworkConfig(
        host,
        port,
        threadCount,
        compressionLevel,
        readTimeoutSeconds,
        playTimeoutSeconds,
        reuseAddress,
        rateLimitBurst,
        rateLimitPacketsPerSecond,
        serverName,
        motd,
        maxPlayers,
        auth,
    )

    val time = System.currentTimeMillis()
    NetworkInternal.init(networkConfig, logger, JsonConfigService).whenComplete { _: Any?, error: Throwable? ->
        if (error != null) {
            logger.error("Could not start the network transport", error)
        } else {
            logger.info("Networking starting took ${System.currentTimeMillis() - time} ms")
        }
    }
    Kernel.addStopTask { NetworkInternal.shutdown() }
}

private fun loadAuth(section: ConfigSection, logger: Logger): AuthConfig {
    val random = Random()
    val uuid = UUID(random.nextLong(), random.nextLong()).toString()
    val online = section.getBoolean("online", true)

    val auth = AuthConfig(
        online = online,
        sessionServiceUrl = section.getString("session-service-url", "https://sessions.hytale.com"),
        audience = uuid,
        serverSessionToken = null,
        serverIdentityToken = null,
        password = section.getString("password"),
    )

    if (online) {
        logger.info("Authentication enabled (session service: ${auth.sessionServiceUrl})")
    } else {
        logger.warn("Authentication disabled")
    }
    return auth
}
