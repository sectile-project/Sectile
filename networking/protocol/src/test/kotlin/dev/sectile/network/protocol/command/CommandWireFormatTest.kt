package dev.sectile.network.protocol.command

import dev.sectile.network.protocol.command.contracts.CommandArgData
import dev.sectile.network.protocol.command.contracts.CommandNodeData
import dev.sectile.network.protocol.command.contracts.CommandOptionData
import dev.sectile.network.protocol.command.outbound.ArgValuesResponsePacket
import dev.sectile.network.protocol.command.outbound.CommandTreeSyncPacket
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Locks the command packets to the bytes produced by the former DTO-based implementation
 * (CommandTreeEntry / CommandArgInfo / CommandOptionalArgEntry), captured before it was removed.
 */
class CommandWireFormatTest {

    private class Node(
        override val name: String,
        override val aliases: List<String> = emptyList(),
        override val usageText: String,
        override val description: String? = null,
        override val hint: String = "",
        override val subcommands: List<Node> = emptyList(),
        override val requiredArgs: List<CommandArgData> = emptyList(),
        override val optionalArgs: List<CommandOptionData> = emptyList(),
        val hidden: Boolean = false,
    ) : CommandNodeData<Node>

    private class Arg(
        override val name: String,
        override val argTypeId: String,
        override val description: String? = null,
    ) : CommandArgData {
        override val argTypeName: String get() = name
        override val valueCount: Int get() = 0
    }

    private class Option(override val name: String, override val description: String?) : CommandOptionData {
        override val hint: String get() = ""
        override val argTypeId: String? get() = null
    }

    @Test
    fun `command tree bytes match the legacy encoding and hidden nodes are skipped`() {
        val tp = Node("tp", usageText = "/warp go tp <x>", hint = "<x>", requiredArgs = listOf(Arg("x", "string")))
        val go = Node(
            "go",
            listOf("g"),
            "/warp go <target>",
            "Go somewhere",
            " ...",
            subcommands = listOf(tp, Node("secret", usageText = "/warp go secret", hidden = true)),
            requiredArgs = listOf(Arg("target", "cmd:warp/go:0", "Destination")),
        )
        val list = Node("list", usageText = "/warp list")
        val warp = Node(
            "warp",
            listOf("w", "wp"),
            "/warp <name>",
            "Warps — ünïcode",
            subcommands = listOf(go, Node("admin", usageText = "/warp admin", hidden = true), list),
            requiredArgs = listOf(Arg("name", "warp-name")),
            optionalArgs = listOf(Option("--silent", "No output")),
        )
        val roots = listOf(warp, Node("op", usageText = "/op", hidden = true), Node("ping", usageText = "/ping"))

        val packet = CommandTreeSyncPacket(roots) { !it.hidden }
        val buf = ByteArrayWriteBuffer()
        packet.write(buf)

        assertEquals(LEGACY_TREE, hex(buf.toByteArray()))
        assertEquals(buf.index, packet.size())
    }

    @Test
    fun `arg values response writes only the first count values`() {
        val packet = ArgValuesResponsePacket("player", listOf("Alice", "Alex", "Bob"), count = 2, isComplete = false)
        val buf = ByteArrayWriteBuffer()
        packet.write(buf)

        assertEquals(LEGACY_ARG_VALUES, hex(buf.toByteArray()))
        assertEquals(buf.index, packet.size())
    }

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}

private const val LEGACY_TREE =
    "0102ef0100000000050000000b00000018000000ffffffff2c000000620100006901000093010000ffffffff04776172700201770277700c2f77617270203c6e616d653e13576172707320e2809420c3bc6ec3af636f646502ef0100000000030000000600000018000000ffffffff25000000880000008d000000cb000000ffffffff02676f010167112f7761727020676f203c7461726765743e0c476f20736f6d65776865726501e701000000000300000004000000ffffffffffffffff14000000150000001600000037000000ffffffff027470000f2f7761727020676f207470203c783e0000010700000000000000000200000009000000ffffffff017806737472696e6701780001033c783e010f000000000000000007000000150000001c000000067461726765740d636d643a776172702f676f3a30067461726765740b44657374696e6174696f6e00e701000000000500000006000000ffffffffffffffff11000000120000001300000014000000ffffffff046c697374000a2f77617270206c697374000000000204202e2e2e0001070000000000000000050000000f000000ffffffff046e616d6509776172702d6e616d65046e616d65010b0000000009000000ffffffff0a000000082d2d73696c656e7400094e6f206f7574707574e701000000000500000006000000ffffffffffffffff0c0000000d0000000e0000000f000000ffffffff0470696e6700052f70696e6700000000"
private const val LEGACY_ARG_VALUES = "070000000000070000001300000006706c617965720205416c69636504416c6578020000"
