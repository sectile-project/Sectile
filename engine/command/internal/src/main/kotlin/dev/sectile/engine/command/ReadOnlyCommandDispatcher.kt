package dev.sectile.engine.command

import dev.sectile.engine.api.command.CommandDispatcher

/**
 * Wraps [dispatcher] so that callers holding it cannot downcast to a `CommandRegistry`.
 *
 * `Engine.commands` is public API: if it exposed the real registry, a plugin could register commands
 * outside its scope, which then never get unregistered on plugin shutdown or hot-reload. Registration
 * must go through `scope.commands()`, which tracks ownership.
 */
private class ReadOnlyCommandDispatcher(
    dispatcher: CommandDispatcher,
) : CommandDispatcher by dispatcher

fun readOnlyCommandDispatcher(dispatcher: CommandDispatcher): CommandDispatcher = ReadOnlyCommandDispatcher(dispatcher)
