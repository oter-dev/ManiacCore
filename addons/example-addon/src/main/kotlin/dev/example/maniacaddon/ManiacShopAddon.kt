package dev.example.maniacaddon

import kotlinx.coroutines.CoroutineScope
import ru.hollowhorizon.hollowengine.common.addons.HollowAddonContext
import ru.hollowhorizon.hollowengine.common.addons.HollowAddonEntrypoint

class ManiacShopAddon : HollowAddonEntrypoint {
    override suspend fun load(context: HollowAddonContext, scope: CoroutineScope) {
        context.hostServices.log("${context.descriptor.id} loaded (ManiacCore shop addon scaffold)")
    }
}
