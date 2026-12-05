package dev.oter.maniacaddon.shop

import dev.oter.maniacaddon.shop.ui.CustomizationTab
import dev.oter.maniacaddon.shop.ui.ShopTab
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.addon.ManiacAddonContext
import dev.oter.maniaccore.api.addon.ManiacAddonEntrypoint
import dev.oter.maniaccore.api.state.Disposable
import kotlinx.coroutines.CoroutineScope

class ManiacShopAddon : ManiacAddonEntrypoint {
    private val disposables = mutableListOf<Disposable>()

    override suspend fun load(context: ManiacAddonContext, scope: CoroutineScope) {
        context.logger.info("Loading Maniac Shop & Customization addon...")

        // Серверная часть (работает и на Dedicated Server, и в Singleplayer)
        ShopServerController.register(context)

        // Клиентский UI и партиклы косметики
        context.onClient {
            ShopClientState.init(context)
            CosmeticParticleRenderer.register(context)

            val hub = ManiacApi.hubOrNull()
            if (hub != null) {
                disposables += hub.registerTab(ShopTab())
                disposables += hub.registerTab(CustomizationTab())
            }
        }

        context.logger.info("Maniac Shop & Customization ready (${ShopCatalog.items.size} items in catalog).")
    }

    override suspend fun unload(context: ManiacAddonContext) {
        disposables.forEach(Disposable::dispose)
        disposables.clear()
    }
}