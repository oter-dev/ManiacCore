package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.api.state.Disposable
import dev.oter.maniaccore.api.ui.HubService
import dev.oter.maniaccore.api.ui.HubTab
import dev.oter.maniaccore.api.ui.HudService
import dev.oter.maniaccore.api.ui.HudWidget
import dev.oter.maniaccore.api.ui.ToastKind
import net.minecraft.client.Minecraft
import java.util.concurrent.CopyOnWriteArrayList

object CoreHubService : HubService {
    private val tabMap = linkedMapOf<String, HubTab>()

    data class ToastEntry(val message: String, val kind: ToastKind, val createdAtMs: Long)
    val toasts = CopyOnWriteArrayList<ToastEntry>()

    override fun registerTab(tab: HubTab): Disposable {
        synchronized(tabMap) {
            tabMap[tab.id] = tab
        }
        return Disposable { unregisterTab(tab.id) }
    }

    override fun unregisterTab(id: String) {
        synchronized(tabMap) {
            tabMap.remove(id)
        }
    }

    override fun tabs(): List<HubTab> = synchronized(tabMap) {
        tabMap.values.sortedBy { it.order }
    }

    override fun showToast(message: String, kind: ToastKind) {
        toasts += ToastEntry(message, kind, System.currentTimeMillis())
        while (toasts.size > 4) {
            toasts.removeFirstOrNull()
        }
    }

    override fun openHub(initialTabId: String?) {
        val mc = Minecraft.getInstance()
        mc.execute {
            mc.setScreen(HubScreen(initialTabId ?: "home"))
        }
    }

    override fun closeHub() {
        val mc = Minecraft.getInstance()
        mc.execute {
            if (mc.screen is HubScreen) {
                mc.setScreen(null)
            }
        }
    }
}

object CoreHudService : HudService {
    private val widgetMap = linkedMapOf<String, HudWidget>()

    override fun registerWidget(widget: HudWidget): Disposable {
        synchronized(widgetMap) {
            widgetMap[widget.id] = widget
        }
        return Disposable {
            synchronized(widgetMap) { widgetMap.remove(widget.id) }
        }
    }

    override fun widgets(): List<HudWidget> = synchronized(widgetMap) {
        widgetMap.values.sortedBy { it.order }
    }
}