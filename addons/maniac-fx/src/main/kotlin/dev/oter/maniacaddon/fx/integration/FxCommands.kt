package dev.oter.maniacaddon.fx.integration

import com.google.gson.JsonObject
import com.mojang.brigadier.arguments.FloatArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.config.QualityMode
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.VanillaOptimizer
import dev.oter.maniacaddon.fx.vfx.FxManager
import dev.oter.maniacaddon.fx.vfx.FxPreset
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent
import kotlin.math.floor

object FxCommands {
    const val ADDON_ID = "maniac-fx"

    @SubscribeEvent
    fun onRegisterClientCommands(event: RegisterClientCommandsEvent) {
        val presetNames = FxPreset.entries.map { it.id }
        val qualityNames = QualityMode.entries.map { it.name.lowercase() }

        event.dispatcher.register(
            Commands.literal("maniacfx")
                .then(
                    Commands.literal("portal").executes { ctx ->
                        val player = Minecraft.getInstance().player ?: return@executes 0
                        val look = player.lookAngle
                        val tx = player.x + look.x * 3.5
                        val tz = player.z + look.z * 3.5
                        val ty = snapToGround(tx, player.y, tz)
                        FxManager.spawn(FxPreset.ABYSS_PORTAL.id, tx, ty, tz, scale = 1.0f)
                        ctx.source.sendSuccess({ Component.literal("§d[ManiacFX] §fПризван портал Бездны.") }, false)
                        1
                    }
                )
                .then(
                    Commands.literal("editor").executes {
                        dev.oter.maniacaddon.fx.common.ManiacFxApi.openEditor("abyss_portal")
                        1
                    }
                )
                .then(
                    Commands.literal("play")
                        .then(
                            Commands.argument("preset", StringArgumentType.word())
                                .suggests { _, b -> SharedSuggestionProvider.suggest(presetNames, b) }
                                .executes { ctx ->
                                    val id = StringArgumentType.getString(ctx, "preset")
                                    spawnInFront(
                                        id, 1.0f, -1f,
                                        onOk = { msg -> ctx.source.sendSuccess({ msg }, false) },
                                        onFail = { msg -> ctx.source.sendFailure(msg) }
                                    )
                                }
                                .then(
                                    Commands.argument("scale", FloatArgumentType.floatArg(0.2f, 5f))
                                        .executes { ctx ->
                                            val id = StringArgumentType.getString(ctx, "preset")
                                            val sc = FloatArgumentType.getFloat(ctx, "scale")
                                            spawnInFront(
                                                id, sc, -1f,
                                                onOk = { msg -> ctx.source.sendSuccess({ msg }, false) },
                                                onFail = { msg -> ctx.source.sendFailure(msg) }
                                            )
                                        }
                                )
                        )
                )
                .then(
                    Commands.literal("quality")
                        .then(
                            Commands.argument("mode", StringArgumentType.word())
                                .suggests { _, b -> SharedSuggestionProvider.suggest(qualityNames, b) }
                                .executes { ctx ->
                                    val raw = StringArgumentType.getString(ctx, "mode")
                                    val mode = QualityMode.fromName(raw)
                                    if (mode == null) {
                                        ctx.source.sendFailure(Component.literal("§cНеизвестный режим: $raw"))
                                        return@executes 0
                                    }
                                    FxConfig.current.qualityMode = mode
                                    syncConfigToServer()
                                    ctx.source.sendSuccess({
                                        Component.literal("§b[ManiacFX] §fРежим оптимизации: §e${mode.displayName}")
                                    }, false)
                                    1
                                }
                        )
                )
                .then(
                    Commands.literal("hud").executes { ctx ->
                        FxConfig.current.showProfilerHud = !FxConfig.current.showProfilerHud
                        syncConfigToServer()
                        val st = if (FxConfig.current.showProfilerHud) "§aВКЛ" else "§cВЫКЛ"
                        ctx.source.sendSuccess({ Component.literal("§b[ManiacFX] §fПрофилировщик FPS: $st") }, false)
                        1
                    }
                )
                .then(
                    Commands.literal("vanillaopt").executes { ctx ->
                        FxConfig.current.autoOptimizeVanilla = !FxConfig.current.autoOptimizeVanilla
                        if (!FxConfig.current.autoOptimizeVanilla) VanillaOptimizer.restoreDefaults()
                        syncConfigToServer()
                        val st = if (FxConfig.current.autoOptimizeVanilla) "§aВКЛ" else "§cВЫКЛ"
                        ctx.source.sendSuccess({ Component.literal("§b[ManiacFX] §fАвто-оптимизация настроек: $st") }, false)
                        1
                    }
                )
                .then(
                    Commands.literal("clear").executes { ctx ->
                        FxManager.clearAll()
                        ctx.source.sendSuccess({ Component.literal("§b[ManiacFX] §fВсе эффекты очищены.") }, false)
                        1
                    }
                )
                .then(
                    Commands.literal("list").executes { ctx ->
                        val fps = AdaptiveFpsGovernor.emaFps.toInt()
                        ctx.source.sendSuccess({
                            Component.literal("§b[ManiacFX] §7FPS: §a$fps §7| Эффекты: §f${presetNames.joinToString(", ")}")
                        }, false)
                        1
                    }
                )
        )
    }

    private fun spawnInFront(
        id: String,
        scale: Float,
        duration: Float,
        onOk: (Component) -> Unit,
        onFail: (Component) -> Unit
    ): Int {
        val player = Minecraft.getInstance().player ?: return 0
        val look = player.lookAngle
        val tx = player.x + look.x * 3.5
        val tz = player.z + look.z * 3.5
        val ty = snapToGround(tx, player.y, tz)
        if (!FxManager.spawn(id, tx, ty, tz, scale, duration)) {
            onFail(Component.literal("§cЭффект '$id' не найден. Используйте /maniacfx list"))
            return 0
        }
        onOk(Component.literal("§b[ManiacFX] §fЗапущен эффект §e$id"))
        return 1
    }

    private fun snapToGround(x: Double, y: Double, z: Double): Double {
        val level = Minecraft.getInstance().level ?: return y
        val pos = BlockPos.MutableBlockPos(floor(x).toInt(), floor(y + 1.0).toInt(), floor(z).toInt())
        for (step in 0 until 6) {
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty) {
                return (pos.y + 1).toDouble()
            }
            pos.y -= 1
        }
        return y
    }

    private fun syncConfigToServer() {
        runCatching {
            val payload = JsonObject().apply {
                add("config", FxConfig.current.toJson())
            }
            ManiacApi.network().sendToServer(ADDON_ID, "save_config", payload)
        }
    }
}