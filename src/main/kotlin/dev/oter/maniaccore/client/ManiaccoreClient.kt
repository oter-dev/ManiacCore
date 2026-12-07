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
import dev.oter.maniaccore.client.ui.HorrorFeedbackSystem
import dev.oter.maniaccore.client.ui.ManiacChatManager
import dev.oter.maniaccore.client.ui.ManiacInventoryScreen
import dev.oter.maniaccore.client.ui.ManiacPauseScreen
import dev.oter.maniaccore.client.ui.tabs.AddonsTab
import dev.oter.maniaccore.client.ui.tabs.AdminTab
import dev.oter.maniaccore.client.ui.tabs.HomeTab
import dev.oter.maniaccore.network.AddonMessagePayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent
import net.neoforged.neoforge.client.event.ScreenEvent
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
        NeoForge.EVENT_BUS.addListener(HorrorFeedbackSystem::onRenderGuiLayerPre)
        NeoForge.EVENT_BUS.addListener(HorrorFeedbackSystem::onComputeFov)
        NeoForge.EVENT_BUS.addListener(HorrorFeedbackSystem::onComputeCameraAngles)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTickPre)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRightClickEmpty)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRightClickBlock)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onRightClickItem)
        NeoForge.EVENT_BUS.addListener(ManiacChatManager::onChatReceived)
        NeoForge.EVENT_BUS.addListener(ManiacChatManager::onChatScreenInit)
        NeoForge.EVENT_BUS.addListener(ManiacChatManager::onChatScreenRenderPre)
        NeoForge.EVENT_BUS.addListener(ManiacChatManager::onChatMouseScrolled)
        NeoForge.EVENT_BUS.addListener(::onScreenOpening)
    }

    private fun onScreenOpening(event: ScreenEvent.Opening) {
        // Перехватываем ванильное главное меню и открываем наш веб-интерфейс / браузер
        if (event.newScreen is net.minecraft.client.gui.screens.TitleScreen) {
            // Если браузер еще не открыт или аддон запущен, можно дополнительно
            // отменить ванильный экран или оставить фоном.
            // (Аддон уже автоматически открывает браузер при старте через Desktop.getDesktop().browse)
        }

        if (event.newScreen is PauseScreen && event.newScreen !is ManiacPauseScreen) {
            event.setNewScreen(ManiacPauseScreen())
            return
        }
        val mc = Minecraft.getInstance()
        val player = mc.player
        if (event.newScreen is InventoryScreen &&
            player != null &&
            !player.isCreative &&
            ManiacApi.ventsOrNull()?.isLocalPlayerInVent() != true
        ) {
            event.setNewScreen(ManiacInventoryScreen())
        }
    }

    private fun registerClientPayloads(event: RegisterClientPayloadHandlersEvent) {
        event.register(AddonMessagePayload.TYPE, AddonMessagePayload::handle)
    }

    private fun onClientSetup(event: FMLClientSetupEvent) {
        event.enqueueWork {
            BlixWorldOrbManager.initNetwork()
            HorrorFeedbackSystem.initNetwork()
            Maniaccore.addonManager.loadAll()
        }
    }
}