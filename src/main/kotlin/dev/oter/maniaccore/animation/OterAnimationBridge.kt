package dev.oter.maniaccore.animation

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.neoforged.neoforge.attachment.AttachmentType
import net.neoforged.neoforge.client.network.ClientPacketDistributor
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.handling.IPayloadContext
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import net.neoforged.neoforge.registries.NeoForgeRegistries
import java.util.UUID
import java.util.function.Supplier

data class ThirdPersonPartPose(
    val xPx: Float,
    val yPx: Float,
    val zPx: Float,
    val xRotRad: Float,
    val yRotRad: Float,
    val zRotRad: Float,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val scaleZ: Float = 1f
)

data class ThirdPersonPoseSnapshot(
    val body: ThirdPersonPartPose,
    val head: ThirdPersonPartPose,
    val rightUpperArm: ThirdPersonPartPose,
    val rightForearm: ThirdPersonPartPose,
    val leftUpperArm: ThirdPersonPartPose,
    val leftForearm: ThirdPersonPartPose,
    val rightThigh: ThirdPersonPartPose,
    val rightShin: ThirdPersonPartPose,
    val leftThigh: ThirdPersonPartPose,
    val leftShin: ThirdPersonPartPose
)

class MutableThirdPersonPoseSnapshot {
    class MutablePart(
        var xPx: Float = 0f, var yPx: Float = 0f, var zPx: Float = 0f,
        var xRotRad: Float = 0f, var yRotRad: Float = 0f, var zRotRad: Float = 0f,
        var scaleX: Float = 1f, var scaleY: Float = 1f, var scaleZ: Float = 1f
    ) {
        fun set(x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, sx: Float, sy: Float, sz: Float) {
            xPx = x; yPx = y; zPx = z
            xRotRad = rx; yRotRad = ry; zRotRad = rz
            scaleX = sx; scaleY = sy; scaleZ = sz
        }
    }

    val body = MutablePart()
    val head = MutablePart()
    val rightUpperArm = MutablePart()
    val rightForearm = MutablePart()
    val leftUpperArm = MutablePart()
    val leftForearm = MutablePart()
    val rightThigh = MutablePart()
    val rightShin = MutablePart()
    val leftThigh = MutablePart()
    val leftShin = MutablePart()
}

/**
 * Данные состояния анимации, хранящиеся на сущности игрока через NeoForge Data Attachments
 * (на клиенте и на сервере).
 */
data class OterPlayerAnimAttachment(
    var activeEmoteOrdinal: Int = -1,
    var emoteStartTick: Long = 0L,
    var flags: Byte = 0
)

object OterAttachments {
    val ATTACHMENT_TYPES: DeferredRegister<AttachmentType<*>> =
        DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Maniaccore.MOD_ID)

    val PLAYER_ANIM: DeferredHolder<AttachmentType<*>, AttachmentType<OterPlayerAnimAttachment>> =
        ATTACHMENT_TYPES.register("oter_player_anim", Supplier {
            AttachmentType.builder(Supplier { OterPlayerAnimAttachment() }).build()
        })
}

/**
 * Мост, через который аддон OterEmotes подписывается на клиентскую синхронизацию
 * и отдаёт вычисленные позы для 3D-рендера.
 */
object OterAnimationBridge {
    @Volatile
    var onClientEmoteSync: ((playerUuid: UUID, emoteOrdinal: Int, flags: Byte) -> Unit)? = null

    @Volatile
    var thirdPersonPoseProvider: ((playerUuid: UUID, partialTick: Float) -> ThirdPersonPoseSnapshot?)? = null

    @Volatile
    var populatePoseProvider: ((playerUuid: UUID, partialTick: Float, out: MutableThirdPersonPoseSnapshot) -> Boolean)? = null

    fun sendEmoteToServer(emoteOrdinal: Int, flags: Byte = 0) {
        ClientPacketDistributor.sendToServer(
            OterEmoteRequestPayload(emoteOrdinal.toByte(), flags)
        )
    }

    /**
     * Синхронизирует активную эмоцию новому наблюдателю, как только игрок входит в зону видимости.
     */
    fun onStartTracking(event: PlayerEvent.StartTracking) {
        val viewer = event.entity as? ServerPlayer ?: return
        val target = event.target as? ServerPlayer ?: return
        val att = target.getData(OterAttachments.PLAYER_ANIM)
        if (att.activeEmoteOrdinal >= 0) {
            PacketDistributor.sendToPlayer(
                viewer,
                OterEmoteSyncPayload(target.id, att.activeEmoteOrdinal.toByte(), att.flags)
            )
        }
    }
}

/**
 * Клиент -> Сервер: минимальный пакет запроса эмоции (всего 2 байта полезной нагрузки).
 */
data class OterEmoteRequestPayload(
    val emoteOrdinal: Byte,
    val flags: Byte
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<OterEmoteRequestPayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "oter_emote_req")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, OterEmoteRequestPayload> = StreamCodec.of(
            { buf, v ->
                buf.writeByte(v.emoteOrdinal.toInt())
                buf.writeByte(v.flags.toInt())
            },
            { buf ->
                OterEmoteRequestPayload(buf.readByte(), buf.readByte())
            }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val sp = context.player() as? ServerPlayer ?: return@enqueueWork
            if (sp.isSpectator) return@enqueueWork
            if (ManiacApi.ventsOrNull()?.isPlayerInVent(sp.uuid) == true) return@enqueueWork

            val tick = sp.level().gameTime
            sp.setData(
                OterAttachments.PLAYER_ANIM,
                OterPlayerAnimAttachment(emoteOrdinal.toInt(), tick, flags)
            )

            // Рассылка (4..6 байт) только игрокам, отслеживающим этого игрока, и ему самому
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                sp,
                OterEmoteSyncPayload(sp.id, emoteOrdinal, flags)
            )
        }
    }
}

/**
 * Сервер -> Клиенты: бинарный пакет синхронизации (~5 байт вместо ~90 байт JSON).
 * Использует entityId (VarInt) вместо 16-байтного UUID.
 */
data class OterEmoteSyncPayload(
    val entityId: Int,
    val emoteOrdinal: Byte,
    val flags: Byte
) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<out CustomPacketPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<OterEmoteSyncPayload>(
            ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "oter_emote_sync")
        )

        val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, OterEmoteSyncPayload> = StreamCodec.of(
            { buf, v ->
                buf.writeVarInt(v.entityId)
                buf.writeByte(v.emoteOrdinal.toInt())
                buf.writeByte(v.flags.toInt())
            },
            { buf ->
                OterEmoteSyncPayload(buf.readVarInt(), buf.readByte(), buf.readByte())
            }
        )
    }

    fun handle(context: IPayloadContext) {
        context.enqueueWork {
            val level = Minecraft.getInstance().level ?: return@enqueueWork
            val target = level.getEntity(entityId) as? Player ?: return@enqueueWork

            target.setData(
                OterAttachments.PLAYER_ANIM,
                OterPlayerAnimAttachment(emoteOrdinal.toInt(), level.gameTime, flags)
            )

            OterAnimationBridge.onClientEmoteSync?.invoke(target.uuid, emoteOrdinal.toInt(), flags)
        }
    }
}