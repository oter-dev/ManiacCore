package dev.oter.maniacgameplay

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.serialization.Codec
import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.core.interact.CoreManualPickupHandler
import dev.oter.maniacgameplay.client.VentClientSystem
import dev.oter.maniacgameplay.door.DoorLockManager
import dev.oter.maniacgameplay.item.CanisterItem
import dev.oter.maniacgameplay.item.FlashlightItem
import dev.oter.maniacgameplay.item.StudentIdItem
import dev.oter.maniacgameplay.vent.VentBlock
import dev.oter.maniacgameplay.vent.VentNetworkManager
import dev.oter.maniaccore.client.ui.HorrorFeedbackSystem
import net.minecraft.commands.Commands
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.RegisterCommandsEvent
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent
import net.neoforged.neoforge.event.server.ServerStartingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.neoforged.neoforge.registries.DeferredBlock
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredItem
import net.neoforged.neoforge.registries.DeferredRegister

@Mod(ManiacGameplay.MOD_ID)
class ManiacGameplay(modEventBus: IEventBus) {
    companion object {
        const val MOD_ID = "maniacgameplay"

        val BLOCKS: DeferredRegister.Blocks = DeferredRegister.createBlocks(MOD_ID)
        val ITEMS: DeferredRegister.Items = DeferredRegister.createItems(MOD_ID)
        val DATA_COMPONENTS: DeferredRegister.DataComponents = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MOD_ID)
        val SOUNDS: DeferredRegister<SoundEvent> = DeferredRegister.create(Registries.SOUND_EVENT, MOD_ID)

        val VENT_BLOCK: DeferredBlock<VentBlock> = BLOCKS.registerBlock(
            "vent",
            ::VentBlock,
            BlockBehaviour.Properties.of().strength(3.0f).sound(SoundType.METAL).noOcclusion()
        )
        val VENT_ITEM: DeferredItem<BlockItem> = ITEMS.registerSimpleBlockItem(VENT_BLOCK)

        val CANISTER: DeferredItem<CanisterItem> = ITEMS.registerItem(
            "canister",
            ::CanisterItem,
            Item.Properties().stacksTo(1)
        )

        val STUDENT_ID: DeferredItem<StudentIdItem> = ITEMS.registerItem(
            "student_id",
            ::StudentIdItem,
            Item.Properties().stacksTo(1)
        )

        val FLASHLIGHT: DeferredItem<FlashlightItem> = ITEMS.registerItem(
            "flashlight",
            ::FlashlightItem,
            Item.Properties().stacksTo(1)
        )

        val BATTERY: DeferredItem<Item> = ITEMS.registerItem(
            "battery",
            { p -> Item(p) },
            Item.Properties().stacksTo(16)
        )

        val CANISTER_FLUID: DeferredHolder<DataComponentType<*>, DataComponentType<Int>> =
            DATA_COMPONENTS.registerComponentType("canister_fluid") { builder ->
                builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT)
            }

        val STUDENT_ID_DATA: DeferredHolder<DataComponentType<*>, DataComponentType<String>> =
            DATA_COMPONENTS.registerComponentType("student_id_data") { builder ->
                builder.persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8)
            }

        val FLASHLIGHT_BATTERY: DeferredHolder<DataComponentType<*>, DataComponentType<Int>> =
            DATA_COMPONENTS.registerComponentType("flashlight_battery") { builder ->
                builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT)
            }

        val FLASHLIGHT_ON: DeferredHolder<DataComponentType<*>, DataComponentType<Boolean>> =
            DATA_COMPONENTS.registerComponentType("flashlight_on") { builder ->
                builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL)
            }

        val SOUND_VENT_ENTER: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_enter")
        val SOUND_VENT_CRAWL: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_crawl")
        val SOUND_VENT_EXIT: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_exit")
        val SOUND_PICKUP_ITEM: DeferredHolder<SoundEvent, SoundEvent> = registerSound("pickup_item")
        val SOUND_BLIX_ABSORB: DeferredHolder<SoundEvent, SoundEvent> = registerSound("blix_absorb")

        val SOUND_DOOR_LOCK: DeferredHolder<SoundEvent, SoundEvent> = registerSound("door_lock")
        val SOUND_DOOR_UNLOCK: DeferredHolder<SoundEvent, SoundEvent> = registerSound("door_unlock")
        val SOUND_DOOR_RATTLE: DeferredHolder<SoundEvent, SoundEvent> = registerSound("door_rattle")
        val SOUND_DOOR_BASH: DeferredHolder<SoundEvent, SoundEvent> = registerSound("door_bash")
        val SOUND_LOCKPICK_FAIL: DeferredHolder<SoundEvent, SoundEvent> = registerSound("lockpick_fail")
        val SOUND_FLASHLIGHT_CLICK: DeferredHolder<SoundEvent, SoundEvent> = registerSound("flashlight_click")
        val SOUND_FLASHLIGHT_HUM: DeferredHolder<SoundEvent, SoundEvent> = registerSound("flashlight_hum")
        val SOUND_POWER_OFF: DeferredHolder<SoundEvent, SoundEvent> = registerSound("power_off")
        val SOUND_STUMBLE: DeferredHolder<SoundEvent, SoundEvent> = registerSound("stumble")
        val SOUND_LEAN_RUSTLE: DeferredHolder<SoundEvent, SoundEvent> = registerSound("lean_rustle")

        private fun registerSound(name: String): DeferredHolder<SoundEvent, SoundEvent> =
            SOUNDS.register(name) { -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)) }
    }

    init {
        BLOCKS.register(modEventBus)
        ITEMS.register(modEventBus)
        DATA_COMPONENTS.register(modEventBus)
        SOUNDS.register(modEventBus)

        VentNetworkManager.initNetwork()
        DoorLockManager.initNetwork()

        NeoForge.EVENT_BUS.addListener(::onServerStarting)
        NeoForge.EVENT_BUS.addListener(::onServerTick)
        NeoForge.EVENT_BUS.addListener(::onIncomingDamage)
        NeoForge.EVENT_BUS.addListener(::onPlayerDeath)
        NeoForge.EVENT_BUS.addListener(::onTooltip)
        NeoForge.EVENT_BUS.addListener(::onRegisterCommands)
        NeoForge.EVENT_BUS.addListener(DoorLockManager::onBlockRightClickServer)

        if (FMLEnvironment.getDist().isClient) {
            VentClientSystem.init(modEventBus)
            DoorLockManager.initClient()
        }
    }

    private fun onServerStarting(event: ServerStartingEvent) {
        VentNetworkManager.bindWorld(event.server.getWorldPath(LevelResource.ROOT))
    }

    private fun onServerTick(event: ServerTickEvent.Post) {
        VentNetworkManager.tickServerSessions()
    }

    private fun onIncomingDamage(event: LivingIncomingDamageEvent) {
        val sp = event.entity as? ServerPlayer ?: return
        if (VentNetworkManager.isInVent(sp.uuid)) {
            event.setCanceled(true)
        }
    }

    private fun onPlayerDeath(event: LivingDeathEvent) {
        val victim = event.entity as? ServerPlayer ?: return
        val role = ManiacApi.game().matchState.value.players[victim.uuid]?.role
        val killer = event.source.entity as? ServerPlayer
        val killerRole = killer?.let { ManiacApi.game().matchState.value.players[it.uuid]?.role }

        if (role == DormRole.SURVIVOR || killerRole == DormRole.MANIAC) {
            val ticket = StudentIdItem.createForPlayer(victim, status = "ВЫБЫЛ")
            CoreManualPickupHandler.spawnManualStack(victim.level(), victim.x, victim.y, victim.z, ticket)

            if (killer != null && killer.uuid != victim.uuid) {
                val reward = ManiacApi.config().config.value.blixKillReward
                ManiacApi.economy().grant(killer.uuid, reward, "maniac_kill")
            }
            ManiacApi.game().setPlayerRole(victim.uuid, victim.name.string, DormRole.SPECTATOR, alive = false)
        }
    }

    private fun onTooltip(event: ItemTooltipEvent) {
        val stack = event.itemStack
        if (stack.`is`(CANISTER.get())) {
            val fluid = CanisterItem.getFluid(stack)
            event.toolTip.add(Component.literal("§7Заполнено жидкости: §e$fluid §7/ §f${CanisterItem.MAX_FLUID} мл"))
            event.toolTip.add(Component.literal("§8ПКМ по воде/жидкости набирает +250 мл"))
        } else if (stack.`is`(VENT_ITEM.get())) {
            event.toolTip.add(Component.literal("§cТолько для Маньяка: §7ПКМ / [F] вход в сеть вентиляции"))
        } else if (stack.`is`(STUDENT_ID.get())) {
            val data = StudentIdItem.readData(stack)
            event.toolTip.add(Component.literal("§7Владелец: §f${data.nickname} §8(${data.ticketNumber})"))
            event.toolTip.add(Component.literal("§eПКМ §7— осмотреть студенческий билет"))
        } else if (stack.`is`(FLASHLIGHT.get())) {
            val bat = FlashlightItem.getBattery(stack)
            val isOn = FlashlightItem.isOn(stack)
            event.toolTip.add(Component.literal("§7Заряд батареи: §e$bat%"))
            event.toolTip.add(Component.literal(if (isOn) "§aСостояние: Включен" else "§cСостояние: Выключен"))
        }
    }

    private fun onRegisterCommands(event: RegisterCommandsEvent) {
        event.dispatcher.register(
            Commands.literal("maniac")
                .then(
                    Commands.literal("power")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.argument("state", StringArgumentType.word())
                                .executes { ctx ->
                                    val stateArg = StringArgumentType.getString(ctx, "state").lowercase()
                                    val powerOn = stateArg == "on"

                                    val server = ctx.source.server
                                    for (player in server.playerList.players) {
                                        HorrorFeedbackSystem.worldPowerOn = powerOn
                                        ManiacApi.network().sendToPlayer(player.uuid, Maniaccore.MOD_ID, "power_state", com.google.gson.JsonObject().apply {
                                            addProperty("powerOn", powerOn)
                                        })
                                        if (!powerOn) {
                                            player.level().playSound(
                                                null, player.x, player.y, player.z,
                                                SOUND_POWER_OFF.get(), SoundSource.PLAYERS, 1.0f, 1.0f
                                            )
                                        }
                                    }

                                    ctx.source.sendSuccess({ Component.literal(if (powerOn) "§aЭлектричество в общежитии включено!" else "§cЭлектричество во всём общежитии вырублено!") }, true)
                                    1
                                }
                        )
                )
                .then(
                    Commands.literal("test")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("spawn")
                                .then(
                                    Commands.literal("student_id")
                                        .executes { ctx ->
                                            val p = ctx.source.playerOrException
                                            val ticket = StudentIdItem.createForPlayer(p, "ВЫБЫЛ")
                                            CoreManualPickupHandler.spawnManualStack(p.level(), p.x, p.y, p.z, ticket)
                                            ctx.source.sendSuccess({ Component.literal("§aСтуденческий билет положен на пол в ногах!") }, false)
                                            1
                                        }
                                )
                        )
                )
                .then(
                    Commands.literal("vent")
                        .requires { it.hasPermission(2) }
                        .then(
                            Commands.literal("set")
                                .then(
                                    Commands.argument("building", StringArgumentType.word())
                                        .then(
                                            Commands.argument("floor", StringArgumentType.word())
                                                .then(
                                                    Commands.argument("room", StringArgumentType.greedyString())
                                                        .executes { ctx ->
                                                            val p = ctx.source.playerOrException
                                                            val hit = p.pick(5.0, 0f, false)
                                                            if (hit.type != HitResult.Type.BLOCK || hit !is BlockHitResult) {
                                                                ctx.source.sendFailure(Component.literal("§cНаведи прицел на блок вентиляции"))
                                                                return@executes 0
                                                            }
                                                            val b = StringArgumentType.getString(ctx, "building")
                                                            val f = StringArgumentType.getString(ctx, "floor")
                                                            val r = StringArgumentType.getString(ctx, "room")
                                                            if (VentNetworkManager.updateVentMeta(hit.blockPos, b, f, r)) {
                                                                ctx.source.sendSuccess({ Component.literal("§aВентиляция обновлена: $b / $f / $r") }, true)
                                                            } else {
                                                                ctx.source.sendFailure(Component.literal("§cЭто не зарегистрированный блок вентиляции"))
                                                            }
                                                            1
                                                        }
                                                )
                                        )
                                )
                        )
                )
        )
    }
}