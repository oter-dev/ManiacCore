package dev.oter.maniacgameplay

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.serialization.Codec
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniacgameplay.client.VentClientSystem
import dev.oter.maniacgameplay.item.CanisterItem
import dev.oter.maniacgameplay.vent.VentBlock
import dev.oter.maniacgameplay.vent.VentNetworkManager
import net.minecraft.commands.Commands
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvent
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

        val CANISTER_FLUID: DeferredHolder<DataComponentType<*>, DataComponentType<Int>> =
            DATA_COMPONENTS.registerComponentType("canister_fluid") { builder ->
                builder.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT)
            }

        val SOUND_VENT_ENTER: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_enter")
        val SOUND_VENT_CRAWL: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_crawl")
        val SOUND_VENT_EXIT: DeferredHolder<SoundEvent, SoundEvent> = registerSound("vent_exit")
        val SOUND_PICKUP_ITEM: DeferredHolder<SoundEvent, SoundEvent> = registerSound("pickup_item")
        val SOUND_BLIX_ABSORB: DeferredHolder<SoundEvent, SoundEvent> = registerSound("blix_absorb")

        private fun registerSound(name: String): DeferredHolder<SoundEvent, SoundEvent> =
            SOUNDS.register(name) { -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, name)) }
    }

    init {
        BLOCKS.register(modEventBus)
        ITEMS.register(modEventBus)
        DATA_COMPONENTS.register(modEventBus)
        SOUNDS.register(modEventBus)

        VentNetworkManager.initNetwork()

        NeoForge.EVENT_BUS.addListener(::onServerStarting)
        NeoForge.EVENT_BUS.addListener(::onServerTick)
        NeoForge.EVENT_BUS.addListener(::onTooltip)
        NeoForge.EVENT_BUS.addListener(::onRegisterCommands)

        if (FMLEnvironment.getDist().isClient) {
            VentClientSystem.init(modEventBus)
        }
    }

    private fun onServerStarting(event: ServerStartingEvent) {
        VentNetworkManager.bindWorld(event.server.getWorldPath(LevelResource.ROOT))
    }

    private fun onServerTick(event: ServerTickEvent.Post) {
        VentNetworkManager.tickServerSessions()
    }

    private fun onTooltip(event: ItemTooltipEvent) {
        val stack = event.itemStack
        if (stack.`is`(CANISTER.get())) {
            val fluid = CanisterItem.getFluid(stack)
            event.toolTip.add(Component.literal("§7Заполнено жидкости: §e$fluid §7/ §f${CanisterItem.MAX_FLUID} мл"))
            event.toolTip.add(Component.literal("§8ПКМ по воде/жидкости набирает +250 мл"))
        } else if (stack.`is`(VENT_ITEM.get())) {
            event.toolTip.add(Component.literal("§cТолько для Маньяка: §7ПКМ / [F] вход в сеть вентиляции"))
        }
    }

    // Команда админа для настройки корпуса/этажа/комнаты вентиляции, на которую смотришь
    private fun onRegisterCommands(event: RegisterCommandsEvent) {
        event.dispatcher.register(
            Commands.literal("maniac")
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