package dev.oter.maniacaddon.fx

import dev.oter.maniacaddon.fx.common.FxPresetLibrary
import dev.oter.maniacaddon.fx.common.ManiacFxApi
import dev.oter.maniacaddon.fx.integration.FxCommands
import dev.oter.maniacaddon.fx.integration.GamePhaseFxWatcher
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.VanillaOptimizer
import dev.oter.maniacaddon.fx.render.FxRenderer
import dev.oter.maniacaddon.fx.render.ProceduralTextures
import dev.oter.maniacaddon.fx.ui.ManiacFxTab
import dev.oter.maniacaddon.fx.ui.VfxStudioScreen
import dev.oter.maniacaddon.fx.vfx.FxManager
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import dev.oter.maniaccore.api.state.Disposable
import kotlinx.coroutines.CoroutineScope
import net.minecraft.client.Minecraft
import net.neoforged.neoforge.common.NeoForge

class ManiacFxEntrypoint : ManiacAddonEntrypoint {
    private var fxTabDisposable: Disposable? = null

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        val addonId = context.descriptor.id
        context.logger.info("Loading ManiacFX engine ($addonId)...")
        FxPresetLibrary.reloadUserPresets()

        context.onServer {
            context.network.onServer(addonId, "save_config") { pktCtx, payload ->
                val cfg = payload.getAsJsonObject("config") ?: return@onServer
                context.logger.info("ManiacFX config update from ${pktCtx.senderName}: $cfg")
            }
        }

        context.onClient {
            ManiacFxApi.bridge = FxManager
            ManiacFxApi.openStudioCallback = { presetId ->
                val mc = Minecraft.getInstance()
                mc.execute {
                    mc.setScreen(VfxStudioScreen(mc.screen, presetId))
                }
            }
            NeoForge.EVENT_BUS.register(FxRenderer)
            NeoForge.EVENT_BUS.register(FxCommands)
            NeoForge.EVENT_BUS.register(GamePhaseFxWatcher)

            val hub = ManiacApi.hubOrNull()
            if (hub != null) {
                fxTabDisposable = hub.registerTab(ManiacFxTab())
            }
            context.logger.info("ManiacFX client pipeline & Hub tab initialized.")
        }
    }

    override suspend fun unload(context: ManiacAddonContext) {
        context.onClient {
            fxTabDisposable?.dispose()
            fxTabDisposable = null
            ManiacFxApi.bridge = null
            ManiacFxApi.openStudioCallback = null

            NeoForge.EVENT_BUS.unregister(FxRenderer)
            NeoForge.EVENT_BUS.unregister(FxCommands)
            NeoForge.EVENT_BUS.unregister(GamePhaseFxWatcher)

            FxManager.clearAll()
            ProceduralTextures.dispose()
            VanillaOptimizer.restoreDefaults()
            AdaptiveFpsGovernor.reset()
        }
        context.logger.info("ManiacFX unloaded cleanly.")
    }
}