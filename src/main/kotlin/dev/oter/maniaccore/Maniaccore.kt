package dev.oter.maniaccore

import com.mojang.serialization.Codec
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.AddonQueryService
import dev.oter.maniaccore.api.addon.RuntimeSide
import dev.oter.maniaccore.api.config.CoreConfigService
import dev.oter.maniaccore.api.economy.EconomyService
import dev.oter.maniaccore.api.event.CoreInitializedEvent
import dev.oter.maniaccore.api.game.MinigameBridgeService
import dev.oter.maniaccore.api.network.AddonNetworkBus
import dev.oter.maniaccore.api.profile.ProfileService
import dev.oter.maniaccore.core.addon.AddonManager
import dev.oter.maniaccore.core.command.ManiacCommands
import dev.oter.maniaccore.core.config.JsonCoreConfigService
import dev.oter.maniaccore.core.economy.CoreEconomyService
import dev.oter.maniaccore.core.game.CoreMinigameBridge
import dev.oter.maniaccore.core.interact.CoreManualPickupHandler
import dev.oter.maniaccore.core.profile.CoreProfileService
import dev.oter.maniaccore.core.server.CoreServerEvents
import dev.oter.maniaccore.core.storage.JsonProfileStorage
import dev.oter.maniaccore.network.CoreNetworkHandler
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent
import net.neoforged.fml.loading.FMLEnvironment
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.registries.DeferredHolder
import net.neoforged.neoforge.registries.DeferredRegister
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger
import dev.oter.maniaccore.animation.OterAnimationBridge
import dev.oter.maniaccore.animation.OterAttachments

@Mod(Maniaccore.MOD_ID)
class Maniaccore(val modEventBus: IEventBus, val modContainer: ModContainer) {
    companion object {
        const val MOD_ID = "maniaccore"
        val LOGGER: Logger = LogManager.getLogger(MOD_ID)
        lateinit var addonManager: AddonManager
            private set

        val DATA_COMPONENTS: DeferredRegister.DataComponents =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MOD_ID)

        val MANUAL_LOOT: DeferredHolder<DataComponentType<*>, DataComponentType<Boolean>> =
            DATA_COMPONENTS.registerComponentType("manual_loot") { builder ->
                builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL)
            }
    }

    init {
        LOGGER.info("Bootstrapping ManiacCore Engine (MC 1.21.10 / NeoForge)")
        DATA_COMPONENTS.register(modEventBus)

        val storage = JsonProfileStorage()
        val profileService = CoreProfileService(storage)
        val economyService = CoreEconomyService(storage, profileService)
        val minigameBridge = CoreMinigameBridge()
        val configService = JsonCoreConfigService().apply { loadFromDisk() }
        val serverEvents = CoreServerEvents(storage, minigameBridge)
        val side = if (FMLEnvironment.getDist().isClient) RuntimeSide.CLIENT else RuntimeSide.SERVER
        addonManager = AddonManager(side)

        CoreNetworkHandler.profileStorage = storage
        CoreNetworkHandler.profileService = profileService
        CoreNetworkHandler.minigameBridge = minigameBridge

        ManiacApi.services.register<ProfileService>(profileService)
        ManiacApi.services.register<EconomyService>(economyService)
        ManiacApi.services.register<MinigameBridgeService>(minigameBridge)
        ManiacApi.services.register<AddonNetworkBus>(CoreNetworkHandler)
        ManiacApi.services.register<AddonQueryService>(addonManager)
        ManiacApi.services.register<CoreConfigService>(configService)

        CoreManualPickupHandler.registerNetwork(configService)

        modEventBus.addListener(CoreNetworkHandler::registerPayloads)
        modEventBus.addListener(::onCommonSetup)

        NeoForge.EVENT_BUS.addListener(serverEvents::onServerStarting)
        NeoForge.EVENT_BUS.addListener(serverEvents::onServerStopping)
        NeoForge.EVENT_BUS.addListener(serverEvents::onPlayerLoggedIn)
        NeoForge.EVENT_BUS.addListener(serverEvents::onPlayerLoggedOut)
        NeoForge.EVENT_BUS.addListener(serverEvents::onServerTick)
        NeoForge.EVENT_BUS.addListener(ManiacCommands::register)

        OterAttachments.ATTACHMENT_TYPES.register(modEventBus)
        NeoForge.EVENT_BUS.addListener(OterAnimationBridge::onStartTracking)
    }

    private fun onCommonSetup(event: FMLCommonSetupEvent) {
        event.enqueueWork {
            ManiacApi.events.post(CoreInitializedEvent())
            if (FMLEnvironment.getDist().isDedicatedServer) {
                addonManager.loadAll()
            }
        }
    }
}