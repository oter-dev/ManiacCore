package dev.oter.maniacaddon.emotes

import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import kotlinx.coroutines.CoroutineScope
import net.neoforged.neoforge.common.NeoForge

class ManiacEmotesAddon : ManiacAddonEntrypoint {

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.logger.info("Initializing ManiacEmotes (Autonomous Addon)...")

        context.onServer {
            EmoteNetworkManager.initServer()
        }

        context.onClient {
            EmoteNetworkManager.initClient()

            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onRenderHand)
            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onClientTick)
            NeoForge.EVENT_BUS.addListener(EmotesClientSystem::onKeyInput)
        }

        context.logger.info("ManiacEmotes loaded successfully.")
    }

    override suspend fun unload(context: ManiacAddonContext) {
        context.logger.info("Unloaded ManiacEmotes.")
    }
}