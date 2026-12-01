package dev.sectile.network.internal.stages

import dev.sectile.network.api.packet.handler.PacketHandlerStorage
import dev.sectile.network.api.player.connection.ConnectionStage
import dev.sectile.network.internal.stages.authentication.AuthenticationStage
import dev.sectile.network.internal.stages.handshake.HandshakeStage
import dev.sectile.network.internal.stages.insecureoptions.InsecureOptionsStage
import dev.sectile.network.internal.stages.password.PasswordStage
import dev.sectile.network.internal.stages.postlogin.PostLoginStage
import dev.sectile.network.internal.stages.prelogin.PreLoginStage

/**
 * Registry of every stage of the connection lifecycle.
 *
 * The registry is the single place that knows the whole lifecycle: which stage implements each
 * [ConnectionStage], how long it lasts and what it does when the connection enters it.
 */
internal object StageRegistry {

    /** Every stage of the lifecycle, in the order the connection walks through them. */
    private val stages = arrayOf(
        HandshakeStage,
        AuthenticationStage,
        InsecureOptionsStage,
        PasswordStage,
        PreLoginStage,
        PostLoginStage,
    )

    /** Registers every stage into the packet handler storage of its connection stage. */
    fun register(storages: Array<PacketHandlerStorage>, environment: StageEnvironment) {
        for (stage in stages) {
            stage.register(storages[stage.stage.ordinal], environment)
        }
    }

    fun stageOf(stage: ConnectionStage): Stage = stages[stage.ordinal]

    fun entryStepsOf(stage: ConnectionStage): Array<StageEntryStep> = stageOf(stage).entrySteps
}
