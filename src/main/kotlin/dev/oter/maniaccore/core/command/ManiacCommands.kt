package dev.oter.maniaccore.core.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.game.MatchPhase
import dev.oter.maniaccore.core.interact.CoreManualPickupHandler
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.EntityArgument
import net.minecraft.commands.arguments.ResourceLocationArgument
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.event.RegisterCommandsEvent

object ManiacCommands {
    fun register(event: RegisterCommandsEvent) {
        event.dispatcher.register(
            Commands.literal("maniac")
                .then(
                    Commands.literal("addons")
                        .executes { ctx ->
                            val list = ManiacApi.addons().listAddons()
                            ctx.source.sendSuccess({ Component.literal("§b[ManiacCore] Аддоны (${list.size}):") }, false)
                            for (a in list) {
                                val err = a.error?.let { " §c($it)" }.orEmpty()
                                ctx.source.sendSuccess({
                                    Component.literal(" §7- §f${a.descriptor.id} §8v${a.descriptor.version} §7[${a.status}]$err")
                                }, false)
                            }
                            1
                        }
                )
                .then(
                    Commands.literal("test")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("skillcheck")
                                .executes { ctx ->
                                    val p = ctx.source.playerOrException
                                    ManiacApi.network().sendToPlayer(p.uuid, Maniaccore.MOD_ID, "start_skillcheck", com.google.gson.JsonObject().apply {
                                        addProperty("title", "ПОЧИНКА ЩИТКА")
                                    })
                                    1
                                }
                        )
                        .then(
                            Commands.literal("spawn")
                                .then(
                                    Commands.literal("item")
                                        .then(
                                            Commands.argument("item_id", ResourceLocationArgument.id())
                                                .executes { ctx ->
                                                    val p = ctx.source.playerOrException
                                                    val id = ResourceLocationArgument.getId(ctx, "item_id").toString()
                                                    if (CoreManualPickupHandler.spawnManualItem(p, id, 1)) {
                                                        ctx.source.sendSuccess({ Component.literal("§aПредмет $id заспавнен в ногах (подбор на F / ПКМ)") }, false)
                                                    } else {
                                                        ctx.source.sendFailure(Component.literal("§cПредмет $id не найден"))
                                                    }
                                                    1
                                                }
                                                .then(
                                                    Commands.argument("count", IntegerArgumentType.integer(1, 64))
                                                        .executes { ctx ->
                                                            val p = ctx.source.playerOrException
                                                            val id = ResourceLocationArgument.getId(ctx, "item_id").toString()
                                                            val cnt = IntegerArgumentType.getInteger(ctx, "count")
                                                            if (CoreManualPickupHandler.spawnManualItem(p, id, cnt)) {
                                                                ctx.source.sendSuccess({ Component.literal("§aПредмет $id x$cnt заспавнен в ногах") }, false)
                                                            } else {
                                                                ctx.source.sendFailure(Component.literal("§cПредмет $id не найден"))
                                                            }
                                                            1
                                                        }
                                                )
                                        )
                                )
                                .then(
                                    Commands.literal("blix")
                                        .then(
                                            Commands.argument("amount", IntegerArgumentType.integer(1, 10000))
                                                .executes { ctx ->
                                                    val p = ctx.source.playerOrException
                                                    val amt = IntegerArgumentType.getInteger(ctx, "amount")
                                                    ManiacApi.economy().grant(p.uuid, amt, "test_blix_orb")
                                                    ctx.source.sendSuccess({ Component.literal("§e+$amt Бл. начислено с анимацией всасывания!") }, false)
                                                    1
                                                }
                                        )
                                )
                        )
                )
                .then(
                    Commands.literal("ban")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.argument("player", EntityArgument.player())
                                .executes { ctx ->
                                    val target = EntityArgument.getPlayer(ctx, "player")
                                    ctx.source.server.commands.performPrefixedCommand(
                                        ctx.source, "ban ${target.name.string} Забанен администратором ManiacCore"
                                    )
                                    1
                                }
                                .then(
                                    Commands.argument("reason", StringArgumentType.greedyString())
                                        .executes { ctx ->
                                            val target = EntityArgument.getPlayer(ctx, "player")
                                            val reason = StringArgumentType.getString(ctx, "reason")
                                            ctx.source.server.commands.performPrefixedCommand(
                                                ctx.source, "ban ${target.name.string} $reason"
                                            )
                                            1
                                        }
                                )
                        )
                )
                .then(
                    Commands.literal("unban")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.argument("name", StringArgumentType.word())
                                .executes { ctx ->
                                    val name = StringArgumentType.getString(ctx, "name")
                                    ctx.source.server.commands.performPrefixedCommand(ctx.source, "pardon $name")
                                    1
                                }
                        )
                )
                .then(
                    Commands.literal("blix")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("get")
                                .then(
                                    Commands.argument("player", EntityArgument.player())
                                        .executes { ctx ->
                                            val target = EntityArgument.getPlayer(ctx, "player")
                                            val bal = ManiacApi.economy().getBalance(target.uuid)
                                            ctx.source.sendSuccess({ Component.literal("§bБаланс ${target.name.string}: §e$bal Бл.") }, false)
                                            1
                                        }
                                )
                        )
                        .then(
                            Commands.literal("add")
                                .then(
                                    Commands.argument("player", EntityArgument.player())
                                        .then(
                                            Commands.argument("amount", IntegerArgumentType.integer(1))
                                                .executes { ctx ->
                                                    val target = EntityArgument.getPlayer(ctx, "player")
                                                    val amount = IntegerArgumentType.getInteger(ctx, "amount")
                                                    val res = ManiacApi.economy().grant(target.uuid, amount, "command")
                                                    ctx.source.sendSuccess({ Component.literal("§aВыдано $amount Бл. игроку ${target.name.string}. Баланс: ${res.newBalance}") }, true)
                                                    1
                                                }
                                        )
                                )
                        )
                        .then(
                            Commands.literal("set")
                                .then(
                                    Commands.argument("player", EntityArgument.player())
                                        .then(
                                            Commands.argument("amount", IntegerArgumentType.integer(0))
                                                .executes { ctx ->
                                                    val target = EntityArgument.getPlayer(ctx, "player")
                                                    val amount = IntegerArgumentType.getInteger(ctx, "amount")
                                                    val res = ManiacApi.economy().setBalance(target.uuid, amount, "command")
                                                    ctx.source.sendSuccess({ Component.literal("§aБаланс ${target.name.string} установлен: ${res.newBalance} Бл.") }, true)
                                                    1
                                                }
                                        )
                                )
                        )
                )
                .then(
                    Commands.literal("game")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("phase")
                                .then(
                                    Commands.argument("phase", StringArgumentType.word())
                                        .executes { ctx ->
                                            val raw = StringArgumentType.getString(ctx, "phase").uppercase()
                                            val phase = runCatching { MatchPhase.valueOf(raw) }.getOrNull()
                                            if (phase == null) {
                                                ctx.source.sendFailure(Component.literal("§cДоступные фазы: ${MatchPhase.entries.joinToString()}"))
                                                return@executes 0
                                            }
                                            val cfg = ManiacApi.config().config.value
                                            val secs = when (phase) {
                                                MatchPhase.HUNT -> cfg.huntSeconds
                                                MatchPhase.PREPARATION -> cfg.preparationSeconds
                                                else -> 0
                                            }
                                            ManiacApi.game().setPhase(phase, durationSeconds = secs)
                                            ctx.source.sendSuccess({ Component.literal("§aФаза установлена: ${phase.displayName}") }, true)
                                            1
                                        }
                                )
                        )
                        .then(
                            Commands.literal("role")
                                .then(
                                    Commands.argument("player", EntityArgument.player())
                                        .then(
                                            Commands.argument("role", StringArgumentType.word())
                                                .executes { ctx ->
                                                    val target = EntityArgument.getPlayer(ctx, "player")
                                                    val raw = StringArgumentType.getString(ctx, "role").uppercase()
                                                    val role = runCatching { DormRole.valueOf(raw) }.getOrNull()
                                                    if (role == null) {
                                                        ctx.source.sendFailure(Component.literal("§cРоли: ${DormRole.entries.joinToString()}"))
                                                        return@executes 0
                                                    }
                                                    ManiacApi.game().setPlayerRole(target.uuid, target.name.string, role, alive = role != DormRole.SPECTATOR)
                                                    ctx.source.sendSuccess({ Component.literal("§aРоль ${target.name.string}: ${role.displayName}") }, true)
                                                    1
                                                }
                                        )
                                )
                        )
                )
        )
    }
}