package dev.oter.maniaccore

import dev.oter.maniaccore.client.ClientEvents
import dev.oter.maniaccore.client.KeyInputHandler
import dev.oter.maniaccore.network.NetworkHandler
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent
import net.neoforged.neoforge.common.NeoForge
import org.apache.logging.log4j.LogManager
import org.apache.logging.log4j.Logger

@Mod(Maniaccore.MOD_ID)
class Maniaccore(val modEventBus: IEventBus, val modContainer: ModContainer) {
    companion object {
        const val MOD_ID = "maniaccore"
        val LOGGER: Logger = LogManager.getLogger(MOD_ID)
    }

    init {
        LOGGER.info("Initializing ManiacCore Core for Minecraft 1.21.x (Kotlin)")

        // Модовая шина (регистрация клавиш, пакетов и т.д.)
        modEventBus.addListener(NetworkHandler::registerPayloads)
        modEventBus.addListener(KeyInputHandler::registerKeys)
        modEventBus.addListener(::onCommonSetup)

        // Игровая шина (регистрация тиков клиента и прочих игровых событий)
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick)
    }

    private fun onCommonSetup(event: FMLCommonSetupEvent) {
        event.enqueueWork {
            LOGGER.info("ManiacCore common setup routine completed successfully.")
        }
    }
}