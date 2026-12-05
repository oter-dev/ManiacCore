package dev.oter.maniaccore.network

import dev.oter.maniaccore.Maniaccore
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.handling.IPayloadContext

object NetworkHandler {
    private const val CHANNEL_VERSION = "1"

    fun registerPayloads(event: RegisterPayloadHandlersEvent) {
        val registrar = event.registrar(CHANNEL_VERSION)

        registrar.playToServer(
            AdminActionPayload.TYPE,
            AdminActionPayload.STREAM_CODEC,
            AdminActionPayload::handle
        )
    }
}

data class AdminActionPayload(val targetPlayer: String, val actionType: String) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<AdminActionPayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "admin_action")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, AdminActionPayload> = StreamCodec.of(
            { buf, value ->
                buf.writeUtf(value.targetPlayer)
                buf.writeUtf(value.actionType)
            },
            { buf ->
                AdminActionPayload(buf.readUtf(), buf.readUtf())
            }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val player = context.player()
            if (player.hasPermissions(2)) {
                Maniaccore.LOGGER.info("Admin ${player.name.string} executed $actionType on target: $targetPlayer")
            }
        }.exceptionally { e ->
            Maniaccore.LOGGER.error("Failed to handle packet admin_action", e)
            null
        }
    }
}