package dev.oter.maniacaddon.emotes

import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import kotlinx.coroutines.CoroutineScope
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.common.NeoForge

class ManiacEmotesAddon : ManiacAddonEntrypoint {

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.logger.info("Initializing ManiacEmotes (Procedural Arm Animation & Emote Wheel)...")

        // 1. Серверная часть
        context.onServer {
            EmoteNetworkManager.initServer()
        }

        // 2. Клиентская часть
        context.onClient {
            EmoteNetworkManager.initClient()

            // Регистрация NeoForge-ивентов для анимации модели и первого лица
            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onRenderLivingPre)
            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onRenderHand)
            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onClientTick)

            // Регистрация клавиши вызова меню (H)
            net.neoforged.fml.ModList.get().getModContainerById("maniaccore")?.ifPresent { container ->
                container.eventBus.addListener(RegisterKeyMappingsEvent::class.java) { event ->
                    EmotesClientSystem.registerKeys(event)
                }
            }
        }

        context.logger.info("ManiacEmotes loaded successfully (${EmoteType.entries.size} procedural emotes ready).")
    }

    override suspend fun unload(context: ManiacAddonContext) {
        context.logger.info("Unloading ManiacEmotes addon.")
    }
}