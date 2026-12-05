package dev.oter.maniacaddon.shop

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.event.PlayerProfileSyncedEvent
import dev.oter.maniaccore.api.state.MutableReactiveState
import dev.oter.maniaccore.api.ui.ToastKind
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class PlayerVisualData(
    val equippedBySlot: Map<CosmeticSlot, String> = emptyMap(),
    val slimModel: Boolean = false,
    val pose: DormPose = DormPose.IDLE
)

data class LocalShopSnapshot(
    val ownedIds: Set<String> = emptySet(),
    val equippedBySlot: Map<CosmeticSlot, String> = emptyMap(),
    val slimModel: Boolean = false,
    val pose: DormPose = DormPose.IDLE
)

object ShopClientState {
    val local = MutableReactiveState(LocalShopSnapshot())
    val remoteVisuals = ConcurrentHashMap<UUID, PlayerVisualData>()

    var previewYaw: Float = 25f
    var previewZoom: Float = 1.0f
    var autoRotate: Boolean = true

    fun init(context: ManiacAddonContext) {
        // Реакция на синхронизацию профиля игрока от ядра
        context.events.subscribe<PlayerProfileSyncedEvent>(ownerId = ShopServerController.ADDON_ID) { event ->
            val sec = event.profile.addonData[ShopServerController.ADDON_ID] ?: JsonObject()
            local.value = parseLocalSnapshot(sec)
        }

        // Toast-подтверждение покупки/экипировки с сервера
        context.network.onClient(ShopServerController.ADDON_ID, "action_result") { _, payload ->
            val ok = payload.get("ok")?.asBoolean ?: false
            val msg = payload.get("message")?.asString ?: return@onClient
            ManiacApi.hubOrNull()?.showToast(msg, if (ok) ToastKind.SUCCESS else ToastKind.ERROR)
        }

        // Визуал конкретного игрока
        context.network.onClient(ShopServerController.ADDON_ID, "visual_sync") { _, payload ->
            parseRemoteVisual(payload)
        }

        // Батч визуалов при входе на сервер
        context.network.onClient(ShopServerController.ADDON_ID, "visual_batch") { _, payload ->
            remoteVisuals.clear()
            val arr = payload.getAsJsonArray("players") ?: return@onClient
            for (el in arr) {
                if (el.isJsonObject) parseRemoteVisual(el.asJsonObject)
            }
        }

        context.network.onClient(ShopServerController.ADDON_ID, "visual_remove") { _, payload ->
            runCatching {
                UUID.fromString(payload.get("uuid")?.asString)
            }.getOrNull()?.let { remoteVisuals.remove(it) }
        }
    }

    fun requestBuy(itemId: String) {
        ManiacApi.network().sendToServer(ShopServerController.ADDON_ID, "buy", JsonObject().apply {
            addProperty("itemId", itemId)
        })
    }

    fun requestEquip(itemId: String) {
        ManiacApi.network().sendToServer(ShopServerController.ADDON_ID, "equip", JsonObject().apply {
            addProperty("itemId", itemId)
        })
    }

    fun requestUnequip(slot: CosmeticSlot) {
        ManiacApi.network().sendToServer(ShopServerController.ADDON_ID, "unequip", JsonObject().apply {
            addProperty("slot", slot.name)
        })
    }

    fun requestCustomization(slimModel: Boolean? = null, pose: DormPose? = null) {
        // Оптимистичное обновление для мгновенного превью в UI + отправка на сервер
        local.update { cur ->
            cur.copy(
                slimModel = slimModel ?: cur.slimModel,
                pose = pose ?: cur.pose
            )
        }
        ManiacApi.network().sendToServer(ShopServerController.ADDON_ID, "set_customization", JsonObject().apply {
            if (slimModel != null) addProperty("slimModel", slimModel)
            if (pose != null) addProperty("pose", pose.id)
        })
    }

    private fun parseLocalSnapshot(sec: JsonObject): LocalShopSnapshot {
        val owned = linkedSetOf<String>()
        sec.getAsJsonArray("owned")?.forEach { el ->
            if (el.isJsonPrimitive) owned += el.asString
        }
        val equipped = parseEquippedMap(sec.getAsJsonObject("equipped"))
        val slim = sec.get("slimModel")?.asBoolean ?: false
        val pose = DormPose.byId(sec.get("pose")?.asString)
        return LocalShopSnapshot(owned, equipped, slim, pose)
    }

    private fun parseRemoteVisual(obj: JsonObject) {
        val uuid = runCatching { UUID.fromString(obj.get("uuid")?.asString) }.getOrNull() ?: return
        val equipped = parseEquippedMap(obj.getAsJsonObject("equipped"))
        val slim = obj.get("slimModel")?.asBoolean ?: false
        val pose = DormPose.byId(obj.get("pose")?.asString)
        remoteVisuals[uuid] = PlayerVisualData(equipped, slim, pose)
    }

    private fun parseEquippedMap(obj: JsonObject?): Map<CosmeticSlot, String> {
        if (obj == null) return emptyMap()
        val result = linkedMapOf<CosmeticSlot, String>()
        for (slot in CosmeticSlot.entries) {
            val id = obj.get(slot.name)?.asString
            if (!id.isNullOrBlank()) result[slot] = id
        }
        return result
    }
}