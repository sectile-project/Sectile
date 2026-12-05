package dev.sectile.engine.command

import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.command.BaseCommand
import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandRegistry
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.Arguments
import dev.sectile.engine.api.player.Player
import dev.sectile.engine.api.world.World
import dev.sectile.engine.command.compiled.CompiledCommand
import dev.sectile.engine.command.scope.ScopedCommandRegistryProvider
import dev.sectile.engine.command.tokenizer.tokenizeCommand
import dev.sectile.engine.internal.InternalPlayer
import dev.sectile.engine.internal.registry.InternalPlayerRegistry
import dev.sectile.engine.internal.registry.InternalWorldRegistry
import dev.sectile.engine.world.SimpleWorld
import dev.sectile.kernel.logger.JavaLoggerFormatter
import dev.sectile.kernel.logger.Logger
import dev.sectile.kernel.logger.LoggerFormatter
import dev.sectile.network.api.packet.OutboundPacket
import dev.sectile.network.api.player.MutablePlayerSessionState
import dev.sectile.network.api.player.PlayerAuthentication
import dev.sectile.network.api.player.PlayerSessionState
import dev.sectile.network.api.player.ScheduledTask
import dev.sectile.network.api.player.connection.ConnectionCloseCode
import dev.sectile.network.api.player.connection.ConnectionKey
import dev.sectile.network.api.player.connection.ConnectionStage
import dev.sectile.network.api.player.connection.PlayerConnection
import dev.sectile.network.protocol.chat.outbound.RawMessagePacket
import dev.sectile.sdk.command.argBoolean
import dev.sectile.sdk.command.argChoices
import dev.sectile.sdk.command.argEnum
import dev.sectile.sdk.command.argPlayer
import dev.sectile.sdk.command.args
import dev.sectile.sdk.command.asPlayerOrNull
import dev.sectile.sdk.command.register
import dev.sectile.sdk.command.subcommand
import java.security.cert.X509Certificate
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CompletableFuture
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class CommandSystemTest {

    private enum class SampleMode {
        SURVIVAL,
        CREATIVE,
    }

    @BeforeTest
    fun resetRegistries() {
        InternalPlayerRegistry.all().toList().forEach(InternalPlayerRegistry::unregister)
        InternalWorldRegistry.all().toList().forEach(InternalWorldRegistry::unregister)
        if (!Engine.isInitialized()) {
            Engine.init(InternalPlayerRegistry, createRegistry(), InternalWorldRegistry)
        }
    }

    @Test
    fun `tokenizer handles quotes apostrophes and escapes`() {
        val tokens = tokenizeCommand("/say \"hello \\\"world\\\"\" 'single quoted' Let's go")
        assertEquals(listOf("say", "hello \"world\"", "single quoted", "Let's", "go"), tokens)

        val inlineFlag = tokenizeCommand("kick Steve --reason=\"bad behavior\" --silent")
        assertEquals(listOf("kick", "Steve", "--reason=bad behavior", "--silent"), inlineFlag)

        assertFailsWith<IllegalArgumentException> {
            tokenizeCommand("say \"unclosed")
        }
    }

    @Test
    fun `executes dsl command with direct args and flags`() {
        val world = SimpleWorld("default", "Default")
        InternalWorldRegistry.register(world)
        val registry = createRegistry()
        val player = createPlayer(world, "Alice")
        world.add(player)

        var captured: String? = null
        registry.register("announce", "Broadcasts a message.") {
            aliases("bc")
            args("count", "message")
            flag("upper", "u", description = "Uppercase message")

            executes { sender, args ->
                val count = args.nextInt() ?: return@executes sender.receiveMessage("Invalid count")
                val rawText = args.nextString() ?: return@executes sender.receiveMessage("Missing message")
                val target = args.nextPlayer()?.username ?: "all"
                val text = if (args.hasFlag("upper", "u")) rawText.uppercase() else rawText
                val message = "x$count -> $target: $text"
                captured = message
                sender.receiveMessage(message)
            }
        }

        val sender = RecordingSender()
        assertTrue(registry.execute(sender, "/bc 3 \"Hello world\" --upper"))
        assertEquals("x3 -> all: HELLO WORLD", captured)
        assertEquals("x3 -> all: HELLO WORLD", sender.messages.last())

        assertTrue(registry.execute(sender, "announce 1 \"Let's go\" Alice"))
        assertEquals("x1 -> Alice: Let's go", captured)

        assertFalse(registry.execute(sender, "announce 1 hi --upper=yes"))
    }

    @Test
    fun `resolves subcommands BaseCommand overrides and enum arguments`() {
        val registry = createRegistry()
        var output = ""

        val gmCmd = object : BaseCommand("gamemode", "Sets game mode", arrayOf("gm"), "sectile.gamemode") {
            init {
                argEnum<SampleMode>("mode")
                subcommand("check", "Checks current mode") {
                    executes { sender, _ ->
                        output = "checked:${sender.name}"
                    }
                }
            }

            override fun execute(sender: CommandSender, args: Arguments) {
                val first = args.nextInt()
                if (first != null && args.size == 2) {
                    output = "variant:$first:${args.nextString()}"
                    return
                }
                args.reset()
                output = "mode:${args.nextEnum<SampleMode>()}"
            }
        }

        registry.register(gmCmd)

        val allowedSender = RecordingSender(permissions = setOf("sectile.gamemode"))
        assertTrue(registry.execute(allowedSender, "gm creative"))
        assertEquals("mode:CREATIVE", output)

        assertTrue(registry.execute(allowedSender, "gamemode 1 testing"))
        assertEquals("variant:1:testing", output)

        assertTrue(registry.execute(allowedSender, "gm check"))
        assertEquals("checked:Tester", output)
    }

    @Test
    fun `asPlayerOrNull distinguishes console sender and player sender`() {
        val world = SimpleWorld("default", "Default")
        InternalWorldRegistry.register(world)
        val player = createPlayer(world, "Bob")
        world.add(player)

        val registry = createRegistry()
        registry.register("me") {
            executes { sender, _ ->
                val p = sender.asPlayerOrNull()
                if (p == null) {
                    sender.receiveMessage("Players only")
                } else {
                    sender.receiveMessage("Hello ${p.username}")
                }
            }
        }

        val console = RecordingSender()
        assertTrue(registry.execute(console, "me"))
        assertEquals("Players only", console.messages.last())

        assertTrue(registry.execute(player, "me"))
        val packets = (player.connection as RecordingConnection).sentPackets
        val msgPacket = packets.filterIsInstance<RawMessagePacket>().last()
        assertEquals("Hello Bob", msgPacket.rawText)
    }

    @Test
    fun `completer suggests commands subcommands args flags and Hytale argTypeIds`() {
        val world = SimpleWorld("lobby", "Lobby")
        InternalWorldRegistry.register(world)
        val alice = createPlayer(world, "Alice")
        val alex = createPlayer(world, "Alex")
        world.add(alice)
        world.add(alex)

        val registry = createRegistry()

        registry.register("kick", "Kicks a player") {
            permission("sectile.kick")
            argPlayer("target")
            argChoices("reason", "spam", "grief")
            flag("silent")
            subcommand("history") {
                executes { _, _ -> }
            }
            executes { _, _ -> }
        }
        registry.register("secret") {
            permission("sectile.secret")
            executes { _, _ -> }
        }

        val sender = RecordingSender(permissions = setOf("sectile.kick"))

        assertEquals(listOf("kick"), registry.suggest(sender, "k"))
        assertEquals(listOf("/kick"), registry.suggest(sender, "/k"))
        assertEquals(setOf("history", "Alice", "Alex"), registry.suggest(sender, "kick ").toSet())
        assertEquals(setOf("Alice", "Alex"), registry.suggest(sender, "kick al").toSet())
        assertEquals(listOf("spam", "grief"), registry.suggest(sender, "kick Alice "))
        assertEquals(listOf("--silent"), registry.suggest(sender, "kick Alice --s"))

        assertEquals(setOf("Alice", "Alex"), registry.completeArgType(sender, "player", "al").toSet())
        assertEquals(listOf("spam"), registry.completeArgType(sender, "cmd:kick:1", "sp"))
    }

    @Test
    fun `compiled tree filters permissions and scope close syncs once`() {
        val sync = CountingSync()
        val registry = DefaultCommandRegistry(logger = TestLogger, sync = sync)

        val scoped = ScopedCommandRegistryProvider(registry)
        scoped.register("public") {
            argBoolean("flag")
            flag("verbose", description = "Verbose output")
            subcommand("go") {
                argPlayer("target")
                executes { _, _ -> }
            }
            executes { _, _ -> }
        }
        scoped.register("admin") {
            permission("sectile.admin")
            executes { _, _ -> }
        }
        assertEquals(2, sync.treeSyncs)

        val viewer = RecordingSender(permissions = emptySet())
        val entries = registry.commands.filter { it.isVisibleTo(viewer) }
        assertEquals(1, entries.size)
        val public = entries[0]
        assertEquals("public", public.name)
        assertEquals("/public <flag>", public.usageText)
        assertEquals(" ...", public.hint)
        assertEquals("boolean", public.requiredArgs[0].argTypeId)
        assertEquals("--verbose", public.optionalArgs[0].name)
        assertEquals("", public.optionalArgs[0].hint)
        assertNull(public.optionalArgs[0].argTypeId)
        assertEquals("/public go <target>", public.subcommands[0].usageText)
        assertEquals("<target>", public.subcommands[0].hint)
        assertEquals("player", public.subcommands[0].requiredArgs[0].argTypeId)

        scoped.close()
        assertNull(registry.resolve("public"))
        assertNull(registry.resolve("admin"))
        assertEquals(3, sync.treeSyncs, "closing a scope with two commands must sync the tree once")
        assertTrue(sync.lastSnapshot.isEmpty())
    }

    @Test
    fun `failures carry the precomputed usage and resolve is case insensitive with names over aliases`() {
        val failures = ArrayList<CommandFailure>()
        val registry = DefaultCommandRegistry(CommandConfig { _, f -> failures.add(f) }, TestLogger)
        registry.register("warp") {
            aliases("tp")
            subcommand("go") {
                args("target")
                executes { _, _ -> throw IllegalArgumentException() }
            }
        }
        registry.register("tp") { executes { _, _ -> } }

        assertEquals("tp", registry.resolve("TP")!!.name)
        assertEquals("warp", registry.resolve("WARP")!!.name)

        assertFalse(registry.execute(RecordingSender(), "WARP GO x"))
        val failure = failures.single() as CommandFailure.InvalidUsage
        assertEquals("/WARP GO", failure.path)
        assertEquals("/warp go <target>", failure.usage)
    }

    @Test
    fun `completion honors quotes and arg type completion respects the limit`() {
        val registry = createRegistry()
        registry.register("say") {
            arg("target", typeId = "say-target") { listOf("a b", "alpha", "alpha", "beta") }
            arg("mode") { listOf("loud", "quiet") }
            executes { _, _ -> }
        }
        val sender = RecordingSender()

        assertEquals(listOf("loud", "quiet"), registry.suggest(sender, "say \"a b\" "))
        assertEquals(listOf("a b", "alpha"), registry.suggest(sender, "say \"a"))
        assertEquals(listOf("a b"), registry.completeArgType(sender, "say-target", "a", limit = 1))
        assertEquals(listOf("a b", "alpha"), registry.completeArgType(sender, "say-target", "a"))
    }

    @Test
    fun `arguments reader supports cursor navigation flags and typed parsing`() {
        val world = SimpleWorld("arena", "Arena")
        InternalWorldRegistry.register(world)
        val target = createPlayer(world, "Steve")
        world.add(target)

        val sampleUuid = UUID.fromString("12345678-1234-1234-1234-1234567890ab")
        val args = Arguments(
            tokens = listOf(
                "7",
                "-4",
                "yes",
                "3.5",
                "creative",
                sampleUuid.toString(),
                "Steve",
                "arena",
                "tail",
            ),
            flags = setOf("shout", "s"),
        )

        assertEquals(9, args.size)
        assertFalse(args.isEmpty)
        assertTrue(args.isNotEmpty)
        assertTrue(args.hasNext())
        assertEquals(9, args.remaining())
        assertTrue(args.isValidIndex(0))
        assertEquals("7", args[0])
        assertNull(args[99])
        assertTrue(args.hasFlag("shout"))
        assertTrue(args.hasFlag("verbose", "s"))

        assertEquals(7, args.nextPositiveInt())
        assertNull(args.nextPositiveInt())
        assertEquals(true, args.nextBoolean())
        assertEquals(3.5, args.nextDouble())
        assertEquals(SampleMode.CREATIVE, args.nextEnum<SampleMode>())
        assertEquals(sampleUuid, args.nextUuid())
        assertSame(target, args.nextPlayer())
        assertSame(world, args.nextWorld())
        assertEquals(1, args.remaining())
        assertEquals("tail", args.nextString())
        assertFalse(args.hasNext())
        assertEquals(42, args.nextInt(42))
        assertEquals(1.5, args.nextDouble(1.5))

        args.seek(1)
        assertEquals(-4, args.nextInt())
        args.move(2)
        assertEquals(SampleMode.CREATIVE, args.nextEnum<SampleMode>())
        args.reset()
        assertEquals(0, args.index)
    }

    @Test
    fun `adhoc commands consume positional tokens via args and respect flags and negative numbers`() {
        val registry = createRegistry()
        registry.register("dbg") {
            flag("shout", "s")
            executes { sender, args ->
                val text = args.nextString() ?: "empty"
                sender.receiveMessage(if (args.hasFlag("shout")) text.uppercase() else text)
            }
        }
        registry.register("add") {
            executes { sender, args ->
                val a = args.nextInt() ?: return@executes sender.receiveMessage("invalid first")
                val b = args.nextInt() ?: return@executes sender.receiveMessage("invalid second")
                sender.receiveMessage("sum=${a + b}")
            }
        }

        val sender = RecordingSender()
        assertTrue(registry.execute(sender, "/dbg"))
        assertTrue(registry.execute(sender, "/dbg hello"))
        assertTrue(registry.execute(sender, "/dbg asdas -s"))
        assertTrue(registry.execute(sender, "/add 12 -4"))
        assertTrue(registry.execute(sender, "/add 12 nope"))

        assertEquals("empty", sender.messages[0])
        assertEquals("hello", sender.messages[1])
        assertEquals("ASDAS", sender.messages[2])
        assertEquals("sum=8", sender.messages[3])
        assertEquals("invalid second", sender.messages[4])
    }

    @Test
    fun `engine player registry resolves by uuid prefix and exact name`() {
        val world = SimpleWorld("spawn", "Spawn")
        InternalWorldRegistry.register(world)
        val al = createPlayer(world, "Al")
        val alice = createPlayer(world, "Alice")
        world.add(al)
        world.add(alice)

        assertSame(world, Engine.worlds.byId("spawn"))
        assertSame(al, Engine.players.byUuid(al.uuid))
        assertSame(al, Engine.players.byName("al"))
        assertSame(alice, Engine.players.byName("ali"))
        assertNull(Engine.players.byNameExact("ali"))
        assertSame(alice, Engine.players.byNameExact("Alice"))
    }

    @Test
    fun `scoped command registry removes custom argTypeId completers on close while keeping builtins`() {
        val world = SimpleWorld("lobby", "Lobby")
        InternalWorldRegistry.register(world)

        val registry = createRegistry()
        val scoped = ScopedCommandRegistryProvider(registry)

        scoped.register(
            object : BaseCommand("warp") {
                init {
                    arg("target", typeId = "warp-target") { listOf("spawn", "arena") }
                    arg("world", typeId = "world") { listOf("lobby") }
                }

                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )

        val sender = RecordingSender()
        assertEquals(listOf("arena", "spawn"), registry.completeArgType(sender, "warp-target", "").sorted())

        scoped.close()

        assertNull(registry.resolve("warp"))
        assertTrue(registry.completeArgType(sender, "warp-target", "").isEmpty())
        assertEquals(listOf("lobby"), registry.completeArgType(sender, "world", ""))
    }

    @Test
    fun `rejects a completer type id already owned by another command and keeps the owner intact`() {
        val registry = createRegistry()
        val sender = RecordingSender()

        registry.register(
            object : BaseCommand("owner") {
                init {
                    arg("item", typeId = "shared-type") { listOf("sword") }
                }

                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )

        assertFailsWith<IllegalStateException> {
            registry.register(
                object : BaseCommand("thief") {
                    init {
                        arg("item", typeId = "shared-type") { listOf("axe") }
                    }

                    override fun execute(sender: CommandSender, args: Arguments) = Unit
                },
            )
        }

        assertNull(registry.resolve("thief"))
        assertEquals(listOf("sword"), registry.completeArgType(sender, "shared-type", ""))

        assertTrue(registry.unregister("owner"))
        assertTrue(registry.completeArgType(sender, "shared-type", "").isEmpty())
    }

    @Test
    fun `registration unregister is idempotent`() {
        val registry = createRegistry()
        val registration = registry.register("once") { executes { _, _ -> } }

        registration.unregister()
        registration.unregister()

        assertNull(registry.resolve("once"))
    }

    @Test
    fun `read only dispatcher does not expose registration`() {
        val dispatcher = readOnlyCommandDispatcher(createRegistry())

        assertFalse(dispatcher is CommandRegistry)
    }

    @Test
    fun `scoped command registry cannot unregister commands from root or other scopes`() {
        val registry = createRegistry()
        registry.register(
            object : BaseCommand("rootcmd") {
                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )

        val scopeA = ScopedCommandRegistryProvider(registry)
        val scopeB = ScopedCommandRegistryProvider(registry)

        scopeA.register(
            object : BaseCommand("cmda") {
                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )
        scopeB.register(
            object : BaseCommand("cmdb") {
                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )

        assertFalse(scopeA.unregister("rootcmd"))
        assertFalse(scopeA.unregister("cmdb"))
        assertTrue(registry.resolve("rootcmd") != null)
        assertTrue(registry.resolve("cmdb") != null)

        assertTrue(scopeA.unregister("cmda"))
        assertNull(registry.resolve("cmda"))

        scopeB.close()
        assertNull(registry.resolve("cmdb"))
        assertTrue(registry.resolve("rootcmd") != null)
    }

    @Test
    fun `direct registration unregister removes command from scoped provider`() {
        val registry = createRegistry()
        val scoped = ScopedCommandRegistryProvider(registry)

        val registration = scoped.register(
            object : BaseCommand("direct") {
                override fun execute(sender: CommandSender, args: Arguments) = Unit
            },
        )

        assertTrue(registry.resolve("direct") != null)
        registration.unregister()
        assertNull(registry.resolve("direct"))
        assertFalse(scoped.unregister("direct"))
    }

    @Test
    fun `preserves command casing uses empty defaults lazily and deduplicates aliases on registration`() {
        val registry = createRegistry()
        var lastSender = ""

        val cmd = object : BaseCommand(
            name = "MixedCase",
            aliases = arrayOf("MyAlias", "myalias", "", "   ", "mixedcase"),
        ) {
            override fun execute(sender: CommandSender, args: Arguments) {
                lastSender = "${sender.name}:${args.isEmpty}:${args.hasFlag("any")}"
            }
        }

        assertEquals("MixedCase", cmd.name)
        assertTrue(cmd.aliases.isNotEmpty())
        assertTrue(cmd.args.isEmpty())
        assertTrue(cmd.flags.isEmpty())
        assertTrue(cmd.subcommands.isEmpty())
        assertNull(cmd.findSubcommand("missing"))
        assertNull(cmd.findFlag("--missing"))

        registry.register(cmd)

        assertSame(cmd, registry.resolve("MixedCase"))
        assertSame(cmd, registry.resolve("mixedcase"))
        assertSame(cmd, registry.resolve("MyAlias"))
        assertSame(cmd, registry.resolve("myalias"))

        val sender = RecordingSender("Tester")
        assertTrue(registry.execute(sender, "MYALIAS"))
        assertEquals("Tester:true:false", lastSender)

        assertTrue(registry.unregister("mixedcase"))
        assertNull(registry.resolve("MixedCase"))
        assertNull(registry.resolve("myalias"))
    }

    @Test
    fun `enforces command and subcommand permissions on execution`() {
        val registry = createRegistry()
        var rootExecuted = false
        var subExecuted = false

        registry.register("admin") {
            permission("sectile.admin")
            subcommand("reload") {
                permission("sectile.admin.reload")
                executes { _, _ -> subExecuted = true }
            }
            executes { _, _ -> rootExecuted = true }
        }

        val noPerms = RecordingSender(permissions = emptySet())
        assertFalse(registry.execute(noPerms, "admin"))
        assertFalse(rootExecuted)
        assertFalse(registry.execute(noPerms, "admin reload"))
        assertFalse(subExecuted)

        val rootOnly = RecordingSender(permissions = setOf("sectile.admin"))
        assertTrue(registry.execute(rootOnly, "admin"))
        assertTrue(rootExecuted)
        assertFalse(registry.execute(rootOnly, "admin reload"))
        assertFalse(subExecuted)

        val fullPerms = RecordingSender(permissions = setOf("sectile.admin", "sectile.admin.reload"))
        assertTrue(registry.execute(fullPerms, "admin reload"))
        assertTrue(subExecuted)
    }

    @Test
    fun `engine writes no text and routes failures from subcommand to parent to server-wide handler`() {
        val global = ArrayList<CommandFailure>()
        val registry = DefaultCommandRegistry(CommandConfig { _, failure -> global.add(failure) }, TestLogger)
        val handledBy = ArrayList<String>()

        registry.register("admin") {
            permission("sectile.admin")
            noPermission { sender -> handledBy.add("admin:${sender.name}") }
            subcommand("reload") {
                permission("sectile.admin.reload")
                executes { _, _ -> }
            }
            subcommand("kick") {
                noPermission { handledBy.add("kick") }
                invalidUsage { _, failure -> handledBy.add("kick-usage:${failure.path}:${failure.detail}") }
                executes { _, _ -> throw IllegalArgumentException("bad target") }
            }
            subcommand("boom") {
                executes { _, _ -> error("kaboom") }
            }
        }

        val sender = RecordingSender(permissions = setOf("sectile.admin"))

        assertFalse(registry.execute(RecordingSender(permissions = emptySet()), "admin"))
        assertEquals(listOf("admin:Tester"), handledBy)

        // Subcommand without its own handler bubbles to the parent.
        assertFalse(registry.execute(sender, "admin reload"))
        assertEquals("admin:Tester", handledBy.last())

        assertFalse(registry.execute(sender, "admin kick Steve"))
        assertEquals("kick-usage:/admin kick:bad target", handledBy.last())

        // Unhandled failures and command-less ones reach the server-wide handler.
        assertFalse(registry.execute(sender, "admin boom"))
        assertFalse(registry.execute(sender, "nope"))
        assertFalse(registry.execute(sender, "say \"unclosed"))
        assertFalse(registry.execute(sender, "admin --help"))
        assertTrue(global[0] is CommandFailure.ExecutionFailed)
        assertEquals("nope", (global[1] as CommandFailure.UnknownCommand).label)
        assertTrue(global[2] is CommandFailure.InvalidSyntax)
        assertEquals("/admin", (global[3] as CommandFailure.HelpRequested).path)

        assertTrue(sender.messages.isEmpty())
    }

    @Test
    fun `default config stays silent`() {
        val sender = RecordingSender()
        assertFalse(createRegistry().execute(sender, "missing"))
        assertTrue(sender.messages.isEmpty())
    }

    private fun createRegistry(): DefaultCommandRegistry = DefaultCommandRegistry(logger = TestLogger)

    private fun createPlayer(world: World, username: String): Player = InternalPlayer(
        connection = RecordingConnection(),
        uuid = UUID.randomUUID(),
        username = username,
        world = world,
    ).also(InternalPlayerRegistry::register)

    private class CountingSync : CommandSync {
        var treeSyncs = 0
        var lastSnapshot: List<CompiledCommand> = emptyList()

        override fun syncTree(player: Player, commands: List<CompiledCommand>) = Unit

        override fun syncTreeToAll(commands: List<CompiledCommand>) {
            treeSyncs++
            lastSnapshot = commands
        }

        override fun invalidateArgCache(argTypeIds: List<String>) = Unit
    }

    private object TestLogger : Logger {
        override val loggerFormatter: LoggerFormatter = JavaLoggerFormatter
        override fun debug(message: String) = Unit
        override fun log(message: String) = Unit
        override fun info(message: String) = Unit
        override fun warn(message: String) = Unit
        override fun error(message: String) = Unit
        override fun error(message: String, throwable: Throwable) = Unit
    }

    private class RecordingSender(
        override val name: String = "Tester",
        override val uuid: UUID = UUID(0L, 1L),
        private val permissions: Set<String> = emptySet(),
    ) : CommandSender {
        val messages = ArrayList<String>()

        override fun receiveMessage(message: String) {
            messages.add(message)
        }

        override fun hasPermission(permission: String): Boolean = permission in permissions
    }

    private class TestSession : MutablePlayerSessionState {
        override var uuid: UUID = UUID(0L, 0L)
        override var username: String = ""
        override var entityId: Int = 0
        override var ready: Boolean = false
        override var viewRadiusChunks: Int = 6
    }

    private class RecordingConnection : PlayerConnection {
        private val sessionState = TestSession()
        val sentPackets = ArrayList<OutboundPacket>()

        override val stage: ConnectionStage = ConnectionStage.POST_LOGIN
        override val session: PlayerSessionState = sessionState
        override val authentication: PlayerAuthentication? = null
        override val clientCertificate: X509Certificate? = null
        override val sniHostname: String? = null

        override fun sendPacket(packet: OutboundPacket) {
            sentPackets.add(packet)
        }

        override fun sendPackets(vararg packets: OutboundPacket) {
            sentPackets.addAll(packets)
        }

        override fun setStage(stage: ConnectionStage, readTimeout: Duration?) = Unit
        override fun setReadTimeout(timeout: Duration?) = Unit
        override fun beginSession(authentication: PlayerAuthentication, entityId: Int) = Unit
        override fun updateSession(block: MutablePlayerSessionState.() -> Unit) = sessionState.block()
        override fun openAuxiliaryStreams(): CompletableFuture<Void> = CompletableFuture.completedFuture(null)
        override fun execute(task: Runnable) = task.run()
        override fun schedule(delay: Duration, task: Runnable): ScheduledTask = ScheduledTask { }
        override fun scheduleAtFixedRate(initialDelay: Duration, period: Duration, task: Runnable): ScheduledTask = ScheduledTask { }

        override fun onDisconnect(listener: Runnable): AutoCloseable = AutoCloseable { }
        override fun <T : Any> getAttribute(key: ConnectionKey<T>): T? = null
        override fun <T : Any> setAttribute(key: ConnectionKey<T>, value: T?) = Unit
        override fun <T : Any> getOrPutAttribute(key: ConnectionKey<T>, defaultValue: () -> T): T = defaultValue()
        override fun disconnect(reason: String) = Unit
        override fun close(code: ConnectionCloseCode, reason: ByteArray?) = Unit
        override fun getIp(): String = "127.0.0.1"
        override fun isOnline(): Boolean = true
    }
}
