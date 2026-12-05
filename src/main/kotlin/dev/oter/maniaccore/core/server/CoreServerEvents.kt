package dev.oter.maniaccore.core.server

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.event.PlayerLeftServerEvent
import dev.oter.maniaccore.core.game.CoreMinigameBridge
import dev.oter.maniaccore.core.storage.JsonProfileStorage
import dev.oter.maniaccore.network.CoreNetworkHandler
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent

class CoreServerEvents(
    private val storage: JsonProfileStorage,
    private val minigameBridge: CoreMinigameBridge
) {
    private var tickCounter = 0L

    fun onServerStarting(event: ServerStartingEvent) {
        CoreNetworkHandler.currentServer = event.server
        storage.bindWorldDirectory(event.server.getWorldPath(LevelResource.ROOT))
        tickCounter = 0L
    }

    fun onServerStopping(event: ServerStoppingEvent) {
        storage.unbind()
        CoreNetworkHandler.currentServer = null
    }

    fun onPlayerLoggedIn(event: PlayerEvent.PlayerLoggedInEvent) {
        val player = event.entity as? ServerPlayer ?: return
        val profile = storage.loadOrCreate(player.uuid, player.name.string)
        CoreNetworkHandler.syncProfileToPlayer(player, profile)
        CoreNetworkHandler.syncMatchStateToPlayer(player, minigameBridge.matchState.value)
        ManiacApi.events.post(PlayerJoinedServerEvent(player.uuid, player.name.string, profile))
    }

    fun onPlayerLoggedOut(event: PlayerEvent.PlayerLoggedOutEvent) {
        val player = event.entity as? ServerPlayer ?: return
        storage.saveAndEvict(player.uuid)
        ManiacApi.events.post(PlayerLeftServerEvent(player.uuid, player.name.string))
    }

    fun onServerTick(event: ServerTickEvent.Post) {
        tickCounter++
        if (tickCounter % 20L == 0L) {
            minigameBridge.tickSecondIfNeeded()
        }
        if (tickCounter % 600L == 0L) {
            storage.flushAll()
        }
    }
}