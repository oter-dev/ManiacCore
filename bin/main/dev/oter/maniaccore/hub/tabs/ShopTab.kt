package dev.oter.maniaccore.hub.tabs

import dev.oter.maniaccore.cosmetics.CosmeticCatalog
import dev.oter.maniaccore.cosmetics.CosmeticItem
import dev.oter.maniaccore.currency.BlixManager
import dev.oter.maniaccore.hub.HubTab
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component

class ShopTab : HubTab {
    override val id = "shop"
    override val title: Component = Component.literal("Магазин")
    private var message: String = ""
    private var messageTicks: Int = 0

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float, contentX: Int, contentY: Int, contentW: Int, contentH: Int) {
        val font = Minecraft.getInstance().font
        guiGraphics.drawString(font, "Магазин — аксессуары, эффекты, анимации", contentX, contentY, 0xFFFFFFFF.toInt(), false)
        guiGraphics.drawString(font, "Баланс: ${BlixManager.getBalance()} бликсов", contentX, contentY + 14, 0xFF55FFFF.toInt(), false)
        if (messageTicks > 0) {
            guiGraphics.drawString(font, message, contentX, contentY + 28, 0xFFFFFF55.toInt(), false)
            messageTicks--
        }

        var y = contentY + 46
        for (item in CosmeticCatalog.items) {
            val owned = CosmeticCatalog.isOwned(item.id)
            val line = "${item.name} [${item.type.displayName}] — ${if (owned) "куплено" else "${item.price} бликсов"}"
            val hover = mouseX >= contentX && mouseX <= contentX + contentW - 10 && mouseY >= y - 2 && mouseY <= y + 10
            val color = when {
                owned -> 0x55FF55
                hover -> 0xFFFFAA
                else -> 0xDDDDDD
            }
            guiGraphics.drawString(font, line, contentX, y, color, false)
            guiGraphics.drawString(font, item.description, contentX + 8, y + 11, 0xFF888888.toInt(), false)
            y += 26
            if (y > contentY + contentH - 20) break
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, contentX: Int, contentY: Int, contentW: Int, contentH: Int): Boolean {
        var y = contentY + 46
        for (item in CosmeticCatalog.items) {
            val hit = mouseX >= contentX.toDouble() && mouseX <= (contentX + contentW - 10).toDouble() && mouseY >= (y - 2).toDouble() && mouseY <= (y + 22).toDouble()
            if (hit) {
                buy(item)
                return true
            }
            y += 26
            if (y > contentY + contentH - 20) break
        }
        return false
    }

    private fun buy(item: CosmeticItem) {
        if (CosmeticCatalog.isOwned(item.id)) {
            message = "«${item.name}» уже куплено"
            messageTicks = 120
            return
        }
        if (BlixManager.spend(item.price)) {
            CosmeticCatalog.markOwned(item.id)
            message = "Куплено: ${item.name}"
        } else {
            message = "Недостаточно бликсов"
        }
        messageTicks = 120
    }
}
