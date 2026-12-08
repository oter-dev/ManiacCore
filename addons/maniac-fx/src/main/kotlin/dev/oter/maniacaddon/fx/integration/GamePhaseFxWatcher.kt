package dev.oter.maniacaddon.fx.integration

import dev.oter.maniacaddon.fx.config.FxConfig
import dev.oter.maniacaddon.fx.vfx.FxManager
import dev.oter.maniacaddon.fx.vfx.FxPreset
import dev.oter.maniaccore.api.ManiacApi
import net.minecraft.client.Minecraft
import net.neoforged.bus.api.SubscribeEvent
import net.neoforged.neoforge.client.event.ClientTickEvent

/**
 * Автоматически подхватывает состояние игры из ManiacCore (роль/фазу матча)
 * и загружает сохранённые настройки игрока из addonData профиля.
 */
object GamePhaseFxWatcher {
    private var lastPhaseName: String? = null
    private var lastRoleName: String? = null
    private var profileLoadedForUuid: String? = null
    private var tickCount = 0

    @SubscribeEvent
    fun onTick(event: ClientTickEvent.Post) {
        if (++tickCount % 20 != 0) return
        val mc = Minecraft.getInstance()
        val player = mc.player ?: return

        runCatching {
            val uuidStr = player.uuid.toString()
            if (profileLoadedForUuid != uuidStr) {
                val section = ManiacApi.profiles().getAddonSection(player.uuid, FxCommands.ADDON_ID)
                if (section.size() > 0) {
                    FxConfig.current.applyFrom(section)
                }
                profileLoadedForUuid = uuidStr
            }

            if (!FxConfig.current.gamePhaseFxEnabled) return@runCatching
            val match = ManiacApi.game().matchState.value
            val phaseName = match.phase.name
            val roleName = match.players[player.uuid]?.role?.name

            if (phaseName != lastPhaseName || roleName != lastRoleName) {
                if (roleName == "MANIAC" && lastRoleName != "MANIAC") {
                    FxManager.spawn(
                        FxPreset.MANIAC_BLOODLUST.id,
                        player.x, player.y, player.z,
                        scale = 1.1f, durationOverride = 3.0f, followEntityId = player.id
                    )
                }
                lastPhaseName = phaseName
                lastRoleName = roleName
            }
        }
    }
}