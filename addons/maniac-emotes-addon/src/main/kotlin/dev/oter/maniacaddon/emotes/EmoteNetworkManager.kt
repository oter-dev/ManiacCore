package dev.oter.maniacaddon.emotes

import com.google.gson.JsonObject
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import java.util.UUID

object EmoteNetworkManager {
    const val ADDON_ID = "maniac-emotes"

    fun initServer() {
        val net = ManiacApi.network()

        // Сервер принимает запрос от игрока на воспроизведение эмоции
        net.onServer(ADDON_ID, "request_emote") { ctx, payload ->
            val senderId = ctx.senderUuid ?: return@onServer
            val emoteId = payload.get("emoteId")?.asString ?: return@onServer
            val emote = EmoteType.byId(emoteId)

            // Валидация: в вентиляции эмоции запрещены
            if (ManiacApi.ventsOrNull()?.isPlayerInVent(senderId) == true) return@onServer

            // Наблюдатели в режиме призрака не могут махать материальным игрокам
            val role = ManiacApi.game().matchState.value.players[senderId]?.role
            if (role == DormRole.SPECTATOR) return@onServer

            // Рассылаем всем клиентам команду воспроизведения процедурной анимации
            net.sendToAll(ADDON_ID, "play_emote", JsonObject().apply {
                addProperty("playerUuid", senderId.toString())
                addProperty("emoteId", emote.id)
                addProperty("durationTicks", emote.durationTicks)
            })
        }
    }

    fun initClient() {
        val net = ManiacApi.network()

        // Клиент получает команду воспроизвести анимацию для конкретного игрока
        net.onClient(ADDON_ID, "play_emote") { _, payload ->
            val uuidStr = payload.get("playerUuid")?.asString ?: return@onClient
            val emoteId = payload.get("emoteId")?.asString ?: return@onClient
            val uuid = runCatching { UUID.fromString(uuidStr) }.getOrNull() ?: return@onClient

            val emote = EmoteType.byId(emoteId)
            EmotesClientSystem.playEmote(uuid, emote)
        }
    }

    fun sendRequestEmote(emote: EmoteType) {
        ManiacApi.network().sendToServer(ADDON_ID, "request_emote", JsonObject().apply {
            addProperty("emoteId", emote.id)
        })
    }
}