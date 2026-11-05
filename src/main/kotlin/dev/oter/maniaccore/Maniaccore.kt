package dev.oter.maniaccore

import dev.oter.maniaccore.network.NetworkHandler
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

@Mod(Maniaccore.MOD_ID)
object Maniaccore {
    const val MOD_ID = "maniaccore"
    val LOGGER: Logger = LogManager.getLogger(MOD_ID)

    init {
        LOGGER.info("Initializing ManiacCore Core for Minecraft 1.21.x (Kotlin)")

        val modBus: IEventBus = net.neoforged.fml.javafmlmod.мFMLJavaModLoadingContext.get().modEventBus

        // Регистрация сети и жизненного цикла
        modBus.addListener(NetworkHandler::registerPayloads)
        modBus.addListener(::onCommonSetup)
    }

    private fun onCommonSetup(event: FMLCommonSetupEvent) {
        event.enqueueWork {
            LOGGER.info("ManiacCore common setup routine completed successfully.")
        }
    }
}