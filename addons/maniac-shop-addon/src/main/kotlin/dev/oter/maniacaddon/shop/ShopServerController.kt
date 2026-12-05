package dev.oter.maniacaddon.shop

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.event.PlayerLeftServerEvent
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

object ShopServerController {
    const val ADDON_ID = "maniac-shop"

    private val onlineVisuals = ConcurrentHashMap<UUID, JsonObject>()

    fun register(context: ManiacAddonContext) {
        val net = context.network

        // Покупка предмета (полная валидация на сервере)
        net.onServer(ADDON_ID, "buy") { pktCtx, payload ->
            val playerId = pktCtx.senderUuid ?: return@onServer
            val itemId = payload.get("itemId")?.asString ?: return@onServer
            val item = ShopCatalog.findById(itemId)
            if (item == null) {
                sendToastResult(context, playerId, false, "Предмет не найден")
                return@onServer
            }

            val profiles = ManiacApi.profiles()
            val section = profiles.getAddonSection(playerId, ADDON_ID)
            val owned = readStringSet(section, "owned")
            if (item.id in owned) {
                sendToastResult(context, playerId, false, "${item.name} уже куплен")
                return@onServer
            }

            val ecoResult = ManiacApi.economy().trySpend(playerId, item.price, "shop:${item.id}")
            if (!ecoResult.success) {
                sendToastResult(context, playerId, false, ecoResult.message)
                return@onServer
            }

            profiles.updateAddonSection(playerId, ADDON_ID, syncToClient = true) { sec ->
                val nextOwned = readStringSet(sec, "owned").apply { add(item.id) }
                writeStringSet(sec, "owned", nextOwned)

                // Сразу экипируем в пустой или соответствующий слот
                val eq = sec.getAsJsonObject("equipped") ?: JsonObject().also { sec.add("equipped", it) }
                eq.addProperty(item.slot.name, item.id)
            }

            broadcastPlayerVisuals(context, playerId)
            sendToastResult(context, playerId, true, "Куплено и надето: ${item.name} (-${item.price} Бл.)")
            context.logger.info("Player ${pktCtx.senderName} bought cosmetic '${item.id}' for ${item.price} blix")
        }

        // Экипировка купленного предмета
        net.onServer(ADDON_ID, "equip") { pktCtx, payload ->
            val playerId = pktCtx.senderUuid ?: return@onServer
            val itemId = payload.get("itemId")?.asString ?: return@onServer
            val item = ShopCatalog.findById(itemId) ?: return@onServer

            val profiles = ManiacApi.profiles()
            val owned = readStringSet(profiles.getAddonSection(playerId, ADDON_ID), "owned")
            if (item.id !in owned) {
                sendToastResult(context, playerId, false, "Сначала купите предмет!")
                return@onServer
            }

            profiles.updateAddonSection(playerId, ADDON_ID, syncToClient = true) { sec ->
                val eq = sec.getAsJsonObject("equipped") ?: JsonObject().also { sec.add("equipped", it) }
                eq.addProperty(item.slot.name, item.id)
            }

            broadcastPlayerVisuals(context, playerId)
            sendToastResult(context, playerId, true, "Надето: ${item.name}")
        }

        // Снятие предмета из слота
        net.onServer(ADDON_ID, "unequip") { pktCtx, payload ->
            val playerId = pktCtx.senderUuid ?: return@onServer
            val slotRaw = payload.get("slot")?.asString ?: return@onServer
            val slot = runCatching { CosmeticSlot.valueOf(slotRaw) }.getOrNull() ?: return@onServer

            ManiacApi.profiles().updateAddonSection(playerId, ADDON_ID, syncToClient = true) { sec ->
                sec.getAsJsonObject("equipped")?.remove(slot.name)
            }

            broadcastPlayerVisuals(context, playerId)
            sendToastResult(context, playerId, true, "Снято: ${slot.displayName}")
        }

        // Изменение модели (Steve/Alex) и позы
        net.onServer(ADDON_ID, "set_customization") { pktCtx, payload ->
            val playerId = pktCtx.senderUuid ?: return@onServer
            val slimModel = payload.get("slimModel")?.asBoolean
            val poseId = payload.get("pose")?.asString?.let { DormPose.byId(it).id }

            ManiacApi.profiles().updateAddonSection(playerId, ADDON_ID, syncToClient = true) { sec ->
                if (slimModel != null) sec.addProperty("slimModel", slimModel)
                if (poseId != null) sec.addProperty("pose", poseId)
            }

            broadcastPlayerVisuals(context, playerId)
        }

        // Синхронизация визуалов при входе/выходе игроков
        context.events.subscribe<PlayerJoinedServerEvent>(ownerId = ADDON_ID) { event ->
            val joinedVisual = buildVisualJson(event.playerId)
            onlineVisuals[event.playerId] = joinedVisual

            // Отправляем новичку визуалы всех уже играющих
            val batch = JsonObject()
            val list = JsonArray()
            for ((_, obj) in onlineVisuals) {
                list.add(obj)
            }
            batch.add("players", list)
            net.sendToPlayer(event.playerId, ADDON_ID, "visual_batch", batch)

            // Рассылаем остальным визуал вошедшего игрока
            net.sendToAll(ADDON_ID, "visual_sync", joinedVisual)
        }

        context.events.subscribe<PlayerLeftServerEvent>(ownerId = ADDON_ID) { event ->
            onlineVisuals.remove(event.playerId)
            net.sendToAll(ADDON_ID, "visual_remove", JsonObject().apply {
                addProperty("uuid", event.playerId.toString())
            })
        }
    }

    private fun broadcastPlayerVisuals(context: ManiacAddonContext, playerId: UUID) {
        val visual = buildVisualJson(playerId)
        onlineVisuals[playerId] = visual
        context.network.sendToAll(ADDON_ID, "visual_sync", visual)
    }

    private fun buildVisualJson(playerId: UUID): JsonObject {
        val sec = ManiacApi.profiles().getAddonSection(playerId, ADDON_ID)
        return JsonObject().apply {
            addProperty("uuid", playerId.toString())
            addProperty("slimModel", sec.get("slimModel")?.asBoolean ?: false)
            addProperty("pose", sec.get("pose")?.asString ?: DormPose.IDLE.id)
            add("equipped", sec.getAsJsonObject("equipped")?.deepCopy() ?: JsonObject())
        }
    }

    private fun sendToastResult(context: ManiacAddonContext, playerId: UUID, ok: Boolean, msg: String) {
        context.network.sendToPlayer(playerId, ADDON_ID, "action_result", JsonObject().apply {
            addProperty("ok", ok)
            addProperty("message", msg)
        })
    }

    private fun readStringSet(sec: JsonObject, key: String): MutableSet<String> {
        val set = linkedSetOf<String>()
        val arr = sec.getAsJsonArray(key) ?: return set
        for (el in arr) {
            if (el.isJsonPrimitive) set += el.asString
        }
        return set
    }

    private fun writeStringSet(sec: JsonObject, key: String, values: Set<String>) {
        val arr = JsonArray()
        values.forEach(arr::add)
        sec.add(key, arr)
    }
}