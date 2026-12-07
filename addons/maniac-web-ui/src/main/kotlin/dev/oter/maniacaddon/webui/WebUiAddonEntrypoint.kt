package dev.oter.maniacaddon.webui

import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import kotlinx.coroutines.CoroutineScope
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.client.gui.screens.options.OptionsScreen
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import net.neoforged.neoforge.common.NeoForge
import java.util.function.Consumer

class WebUiAddonEntrypoint : ManiacAddonEntrypoint {

    @Volatile
    private var active = false
    private var listenersRegistered = false

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.onClient {
            active = true
            AddonRegistry.setSelf(context.descriptor)
            AddonRegistry.refresh()
            WebUi.start()

            if (!listenersRegistered) {
                listenersRegistered = true

                NeoForge.EVENT_BUS.addListener(Consumer<ScreenEvent.Opening> { event ->
                    if (!active) return@Consumer
                    val next = event.newScreen ?: return@Consumer
                    val simpleName = next.javaClass.simpleName
                    when {
                        next is TitleScreen -> {
                            event.newScreen = WebUiMainScreen()
                        }
                        next is PauseScreen || simpleName == "ManiacPauseScreen" -> {
                            event.newScreen = WebUiPauseScreen()
                        }
                        simpleName == "KeyBindsScreen" -> {
                            event.newScreen = WebUiKeyBindsScreen(Minecraft.getInstance().screen)
                        }
                        next is OptionsScreen && !WebUi.bypassOptionsIntercept -> {
                            event.newScreen = WebUiSettingsScreen(Minecraft.getInstance().screen)
                        }
                    }
                })

                NeoForge.EVENT_BUS.addListener(Consumer<ClientTickEvent.Post> { _ ->
                    if (active) {
                        WebUi.tickFallback()
                    }
                })
            }

            runCatching {
                val mc = Minecraft.getInstance()
                mc.execute {
                    if (active && mc.screen is TitleScreen) {
                        mc.setScreen(WebUiMainScreen())
                    }
                }
            }
        }
    }

    override suspend fun unload(context: ManiacAddonContext) {
        active = false
        WebUi.resetFallback()
        WebUi.stop()
    }
}