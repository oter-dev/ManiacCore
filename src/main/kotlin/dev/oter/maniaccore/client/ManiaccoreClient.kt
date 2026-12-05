package dev.oter.maniaccore.client

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.interact.InteractionPromptService
import dev.oter.maniaccore.api.ui.HubService
import dev.oter.maniaccore.api.ui.HudService
import dev.oter.maniaccore.client.ui.BlixHudAnimator
import dev.oter.maniaccore.client.ui.CoreHubService
import dev.oter.maniaccore.client.ui.CoreHudService
import dev.oter.maniaccore.client.ui.DormHudOverlay
import dev.oter.maniaccore.client.ui.tabs.AddonsTab
import dev.oter.maniaccore.client.ui.tabs.AdminTab
import dev.oter.maniaccore.client.ui.tabs.HomeTab
import dev.oter.maniaccore.network.AddonMessagePayload
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent
import net.neoforged.neoforge.common.NeoForge

@Mod(value = Maniaccore.MOD_ID, dist = [Dist.CLIENT])
class ManiaccoreClient(modEventBus: IEventBus, modContainer: ModContainer) {
    init {
        ManiacApi.services.register<HubService>(CoreHubService)
        ManiacApi.services.register<HudService>(CoreHudService)
        ManiacApi.services.register<InteractionPromptService>(CorePromptService)

        BlixHudAnimator.init()

        CoreHubService.registerTab(HomeTab())
        CoreHubService.registerTab(AdminTab())
        CoreHubService.registerTab(AddonsTab())

        modEventBus.addListener(KeyInputHandler::registerKeys)
        modEventBus.addListener(DormHudOverlay::registerLayers)
        modEventBus.addListener(::registerClientPayloads)
        modEventBus.addListener(::onClientSetup)

        NeoForge.EVENT_BUS.addListener(DormHudOverlay::onRenderGuiLayerPre)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRightClickEmpty)
    }

    private fun registerClientPayloads(event: RegisterClientPayloadHandlersEvent) {
        event.register(AddonMessagePayload.TYPE, AddonMessagePayload::handle)
    }

    private fun onClientSetup(event: FMLClientSetupEvent) {
        event.enqueueWork {
            Maniaccore.addonManager.loadAll()
        }
    }
}