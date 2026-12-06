package dev.oter.maniaclobby

import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.event.PlayerJoinedServerEvent
import dev.oter.maniaccore.api.event.PlayerRoleChangedEvent
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.network.CoreNetworkHandler
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.Level
import net.minecraft.world.scores.PlayerTeam
import net.minecraft.world.scores.Team
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.PlayLevelSoundEvent
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister
import java.util.UUID

@Mod(ManiacLobby.MOD_ID)
class ManiacLobby(modEventBus: IEventBus) {
    companion object {
        const val MOD_ID = "maniaclobby"
        private const val SPECTATOR_TEAM = "maniac_spectators"

        val ITEMS: DeferredRegister.Items = DeferredRegister.createItems(MOD_ID)
        val DEAD_COMPASS: DeferredItem<DeadCompassItem> = ITEMS.registerItem(
            "dead_compass",
            ::DeadCompassItem,
            Item.Properties().stacksTo(1)
        )
    }

    init {
        ITEMS.register(modEventBus)

        ManiacApi.events.subscribe<PlayerJoinedServerEvent>(ownerId = MOD_ID) { event ->
            val match = ManiacApi.game().matchState.value
            val currentRole = match.players[event.playerId]?.role
            if (currentRole == null || currentRole == DormRole.NONE) {
                val defaultRole = if (match.phase == MatchPhase.LOBBY) DormRole.LOBBY else DormRole.SPECTATOR
                ManiacApi.game().setPlayerRole(event.playerId, event.username, defaultRole, alive = defaultRole != DormRole.SPECTATOR)
            } else {
                applyRoleStateOnServer(event.playerId, currentRole)
            }
        }

        ManiacApi.events.subscribe<PlayerRoleChangedEvent>(ownerId = MOD_ID) { event ->
            applyRoleStateOnServer(event.playerId, event.newRole)
        }

        ManiacApi.network().onServer(MOD_ID, "spectator_tp") { ctx, payload ->
            val spId = ctx.senderUuid ?: return@onServer
            val role = ManiacApi.game().matchState.value.players[spId]?.role
            if (role != DormRole.SPECTATOR) return@onServer

            val server = CoreNetworkHandler.currentServer ?: return@onServer
            val sp = server.playerList.getPlayer(spId) ?: return@onServer
            val targetId = runCatching { UUID.fromString(payload.get("targetUuid")?.asString) }.getOrNull() ?: return@onServer
            val target = server.playerList.getPlayer(targetId) ?: return@onServer

            sp.teleportTo(target.level(), target.x, target.y + 0.5, target.z, emptySet(), target.yRot, target.xRot, false)
            sp.displayClientMessage(Component.literal("§b[Наблюдатель] Телепортация к ${target.name.string}"), true)
        }

        ManiacApi.network().onServer(MOD_ID, "lobby_control") { ctx, payload ->
            if (!ctx.hasAdminPermission) return@onServer
            when (payload.get("action")?.asString) {
                "start_prep" -> {
                    val map = payload.get("map")?.asString ?: "Корпус №4"
                    val cfg = ManiacApi.config().config.value
                    ManiacApi.game().setPhase(MatchPhase.PREPARATION, map, cfg.preparationSeconds)
                }
                "to_lobby" -> {
                    ManiacApi.game().resetMatch()
                    val server = CoreNetworkHandler.currentServer ?: return@onServer
                    for (p in server.playerList.players) {
                        ManiacApi.game().setPlayerRole(p.uuid, p.name.string, DormRole.LOBBY, alive = true)
                    }
                }
            }
        }

        NeoForge.EVENT_BUS.addListener(::onDamage)
        NeoForge.EVENT_BUS.addListener(::onBlockInteract)
        NeoForge.EVENT_BUS.addListener(::onPlaySound)
        NeoForge.EVENT_BUS.addListener(::onTooltip)

        if (FMLEnvironment.getDist().isClient) {
            ManiacLobbyClient.init()
        }
    }

    private fun applyRoleStateOnServer(playerId: UUID, role: DormRole) {
        val server = CoreNetworkHandler.currentServer ?: return
        val player = server.playerList.getPlayer(playerId) ?: return

        if (role == DormRole.SPECTATOR) {
            ensureSpectatorTeam(server, player)
            player.setGameMode(GameType.ADVENTURE)
            player.abilities.mayfly = true
            player.abilities.flying = true
            player.abilities.invulnerable = true
            player.onUpdateAbilities()
            player.addEffect(MobEffectInstance(MobEffects.INVISIBILITY, Int.MAX_VALUE, 0, false, false, false))
            if (!player.inventory.contains(ItemStack(DEAD_COMPASS.get()))) {
                player.inventory.add(ItemStack(DEAD_COMPASS.get()))
            }
        } else {
            removeSpectatorTeam(server, player)
            player.removeEffect(MobEffects.INVISIBILITY)
            if (!player.isCreative) {
                player.abilities.mayfly = false
                player.abilities.flying = false
                player.abilities.invulnerable = false
                player.onUpdateAbilities()
                // Переводим в Adventure только во время активного матча и только если у игрока нет OP/Креатива
                val phase = ManiacApi.game().matchState.value.phase
                if (phase != MatchPhase.LOBBY && !player.hasPermissions(2)) {
                    player.setGameMode(GameType.ADVENTURE)
                }
            }
        }
    }

    private fun ensureSpectatorTeam(server: MinecraftServer, player: ServerPlayer) {
        val sb = server.scoreboard
        val team: PlayerTeam = sb.getPlayerTeam(SPECTATOR_TEAM) ?: sb.addPlayerTeam(SPECTATOR_TEAM).apply {
            setSeeFriendlyInvisibles(true)
            collisionRule = Team.CollisionRule.NEVER
            nameTagVisibility = Team.Visibility.HIDE_FOR_OTHER_TEAMS
        }
        sb.addPlayerToTeam(player.scoreboardName, team)
    }

    private fun removeSpectatorTeam(server: MinecraftServer, player: ServerPlayer) {
        val sb = server.scoreboard
        val team = sb.getPlayerTeam(SPECTATOR_TEAM) ?: return
        if (sb.getPlayersTeam(player.scoreboardName) == team) {
            sb.removePlayerFromTeam(player.scoreboardName, team)
        }
    }

    private fun isSpectator(player: Player): Boolean =
        ManiacApi.game().matchState.value.players[player.uuid]?.role == DormRole.SPECTATOR

    private fun onDamage(event: LivingIncomingDamageEvent) {
        val player = event.entity as? Player ?: return
        if (isSpectator(player)) event.setCanceled(true)
    }

    private fun onBlockInteract(event: PlayerInteractEvent.LeftClickBlock) {
        if (isSpectator(event.entity)) event.setCanceled(true)
    }

    private fun onPlaySound(event: PlayLevelSoundEvent.AtEntity) {
        val player = event.entity as? Player ?: return
        if (isSpectator(player)) event.setCanceled(true)
    }

    private fun onTooltip(event: ItemTooltipEvent) {
        if (event.itemStack.`is`(DEAD_COMPASS.get())) {
            event.toolTip.add(Component.literal("§bПКМ §7— телепортация к игрокам матча"))
            event.toolTip.add(Component.literal("§8Доступно только в роли Наблюдателя"))
        }
    }
}

class DeadCompassItem(properties: Properties) : Item(properties) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (level.isClientSide) {
            val role = ManiacApi.game().matchState.value.players[player.uuid]?.role
            if (role == DormRole.SPECTATOR || player.hasPermissions(2)) {
                ManiacLobbyClient.openCompassScreen()
            } else {
                player.displayClientMessage(Component.literal("§cКомпас работает только у Наблюдателя"), true)
            }
        }
        return InteractionResult.SUCCESS
    }
}