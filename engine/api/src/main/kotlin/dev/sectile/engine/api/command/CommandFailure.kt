package dev.sectile.engine.api.command

/**
 * Why a command line could not run normally.
 *
 * The engine never writes text to the sender itself: it reports a failure and whoever handles it
 * decides the wording (plain text, translation keys, a multi-language system...).
 *
 * Routing:
 * ```
 * failure of /root sub ──► sub.onFailure ──false──► root.onFailure ──false──► server-wide handler
 * UnknownCommand / InvalidSyntax ─────────────────────────────────────────► server-wide handler
 * ```
 * The server-wide handler is configured by whoever boots the command engine, not by plugins.
 */
sealed interface CommandFailure {

    /** The first token did not match any command or alias. */
    class UnknownCommand(val label: String) : CommandFailure

    /** The raw line could not be tokenized (unbalanced quotes, invalid escapes, control characters). */
    class InvalidSyntax(val input: String, val detail: String?) : CommandFailure

    /** Failures that happen once a command has been resolved. */
    sealed interface OfCommand : CommandFailure {
        /** The (sub)command the failure belongs to. */
        val command: Command

        /** Path typed so far, e.g. `/plugin reload` (may contain aliases). */
        val path: String

        /** Canonical usage line of [command], e.g. `/plugin reload <name>`; precomputed at registration. */
        val usage: String
    }

    /** The sender lacks [permission], required by [command]. */
    class PermissionDenied(
        override val command: Command,
        override val path: String,
        override val usage: String,
        val permission: String,
    ) : OfCommand

    /**
     * The arguments do not fit [command]: a malformed flag, a missing executor, or an
     * [IllegalArgumentException] thrown by the executor. [detail] is its developer-facing message.
     */
    class InvalidUsage(
        override val command: Command,
        override val path: String,
        override val usage: String,
        val detail: String?,
    ) : OfCommand

    /** `--help` was passed, or a command with only subcommands was run without one. */
    class HelpRequested(
        override val command: Command,
        override val path: String,
        override val usage: String,
    ) : OfCommand

    /** The executor threw an unexpected exception (already logged by the engine). */
    class ExecutionFailed(
        override val command: Command,
        override val path: String,
        override val usage: String,
        val cause: Throwable,
    ) : OfCommand
}
