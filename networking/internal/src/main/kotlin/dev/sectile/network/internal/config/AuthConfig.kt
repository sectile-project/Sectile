package dev.sectile.network.internal.config

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Authentication configuration.
 *
 * @param online authentication mode.
 * @param sessionServiceUrl base URL of the Session Service (it is also the expected `iss`).
 * @param audience expected audience in the tokens (`aud`).
 * @param serverSessionToken server session token (Bearer for the Session Service).
 * @param serverIdentityToken server identity token (sent in `AuthGrant`).
 * @param password server password; empty = no password is requested.
 * @param httpTimeout maximum time for HTTP calls to the Session Service. It must be
 *        shorter than the connection read timeout, so that a failure is reported before
 *        the client runs out of time.
 */
class AuthConfig(
    val online: Boolean,
    val sessionServiceUrl: String?,
    val audience: String?,
    val serverSessionToken: String?,
    val serverIdentityToken: String?,
    val password: String?,
    val httpTimeout: Duration = 15.seconds,
) {
    companion object {
        const val SCOPE_CLIENT: String = "hytale:client"
        const val SCOPE_EDITOR: String = "hytale:editor"
    }
}
