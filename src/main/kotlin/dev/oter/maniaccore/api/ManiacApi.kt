package dev.oter.maniaccore.api

import dev.oter.maniaccore.api.addon.AddonQueryService
import dev.oter.maniaccore.api.config.CoreConfigService
import dev.oter.maniaccore.api.economy.EconomyService
import dev.oter.maniaccore.api.event.ManiacEventBus
import dev.oter.maniaccore.api.game.MinigameBridgeService
import dev.oter.maniaccore.api.interact.InteractionPromptService
import dev.oter.maniaccore.api.interact.VentStateService
import dev.oter.maniaccore.api.network.AddonNetworkBus
import dev.oter.maniaccore.api.profile.ProfileService
import dev.oter.maniaccore.api.service.ServiceRegistry
import dev.oter.maniaccore.api.ui.HubService
import dev.oter.maniaccore.api.ui.HudService

object ManiacApi {
    val services: ServiceRegistry = ServiceRegistry()
    val events: ManiacEventBus = ManiacEventBus()

    fun economy(): EconomyService = services.get()
    fun profiles(): ProfileService = services.get()
    fun game(): MinigameBridgeService = services.get()
    fun network(): AddonNetworkBus = services.get()
    fun addons(): AddonQueryService = services.get()
    fun config(): CoreConfigService = services.get()
    fun prompts(): InteractionPromptService = services.get()
    fun promptsOrNull(): InteractionPromptService? = services.getOrNull()
    fun ventsOrNull(): VentStateService? = services.getOrNull()
    fun hub(): HubService = services.get()
    fun hubOrNull(): HubService? = services.getOrNull()
    fun hud(): HudService = services.get()
    fun hudOrNull(): HudService? = services.getOrNull()
}