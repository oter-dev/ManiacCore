package dev.oter.maniaccore.client.ui

import dev.oter.maniaccore.Maniaccore
import dev.oter.maniaccore.api.ManiacApi
import dev.oter.maniaccore.api.game.DormRole
import dev.oter.maniaccore.api.ui.HollowTheme
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.ResourceLocation
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent
import net.neoforged.neoforge.client.event.ScreenEvent
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

object ManiacChatManager {
    data class ChatEntry(
        val senderUuid: UUID?,
        val senderName: String,
        val role: DormRole,
        val text: String,
        val timestampMs: Long,
        val isSystem: Boolean
    )

    private val ICON_MANIAC = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/icon_role_maniac.png")
    private val ICON_SURVIVOR = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/icon_role_survivor.png")
    private val ICON_SPECTATOR = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/icon_role_spectator.png")
    private val ICON_LOBBY = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/icon_role_lobby.png")
    private val CHAT_HEADER = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/chat_header.png")
    private val CHAT_FOOTER = ResourceLocation.fromNamespaceAndPath(Maniaccore.MOD_ID, "textures/gui/chat/chat_footer.png")

    private val history = CopyOnWriteArrayList<ChatEntry>()
    private var scrollOffsetLines = 0

    fun pushLocalNotice(senderName: String, role: DormRole, text: String, isSystem: Boolean = false) {
        history += ChatEntry(null, senderName, role, text, System.currentTimeMillis(), isSystem)
        while (history.size > 150) history.removeFirstOrNull()
        scrollOffsetLines = 0
    }

    fun onChatReceived(event: ClientChatReceivedEvent) {
        if (event is ClientChatReceivedEvent.System && event.isOverlay) return

        val raw = event.message.string
        val playerEvent = event as? ClientChatReceivedEvent.Player
        val senderId = playerEvent?.sender
        val matchPlayers = ManiacApi.game().matchState.value.players

        val isSystem = senderId == null
        val role = senderId?.let { matchPlayers[it]?.role } ?: DormRole.LOBBY
        val cleanText: String
        val senderName: String

        if (playerEvent != null && senderId != null) {
            val matchedName = matchPlayers[senderId]?.name
                ?: Minecraft.getInstance().level?.getPlayerByUUID(senderId)?.name?.string
                ?: "Игрок"
            senderName = matchedName
            cleanText = raw.removePrefix("<$matchedName> ").trim()
        } else {
            senderName = "СИСТЕМА"
            cleanText = raw
        }

        history += ChatEntry(senderId, senderName, role, cleanText, System.currentTimeMillis(), isSystem)
        while (history.size > 150) history.removeFirstOrNull()
        scrollOffsetLines = 0

        event.setCanceled(true)
    }

    // Ставим поле ввода по центру на высоте sh - 24 (над ним помещаются ВСЕ подсказки '/'!)
    fun onChatScreenInit(event: ScreenEvent.Init.Post) {
        val screen = event.screen
        if (screen !is ChatScreen) return
        val sw = screen.width
        val sh = screen.height
        val barW = (sw - 40).coerceAtMost(560)
        val barX = (sw - barW) / 2

        val editBox = screen.children().filterIsInstance<EditBox>().firstOrNull() ?: return
        editBox.setX(barX + 14)
        editBox.setY(sh - 24)
        editBox.setWidth(barW - 28)
    }

    fun renderCompactOverlay(g: GuiGraphics, screenW: Int, screenH: Int) {
        val mc = Minecraft.getInstance()
        if (mc.screen is ChatScreen) return
        val now = System.currentTimeMillis()
        val recent = history.filter { now - it.timestampMs < 6500L }.takeLast(2)
        if (recent.isEmpty()) return

        val font = mc.font
        var y = screenH - 72 - (recent.size - 1) * 24
        for (entry in recent) {
            val age = now - entry.timestampMs
            val alpha = if (age > 5500L) ((6500L - age) / 1000f).coerceIn(0f, 1f) else 1f
            if (alpha <= 0.05f) continue

            val prefix = if (entry.isSystem) "[СИСТЕМА]" else "[${entry.senderName}]"
            val fullLine = "$prefix: ${entry.text}"
            val boxW = (font.width(fullLine) + 42).coerceIn(180, (screenW * 0.62f).toInt())
            val boxX = (screenW - boxW) / 2
            val boxH = 21

            val bgAlpha = (0xB8 * alpha).toInt().shl(24)
            g.fill(boxX, y, boxX + boxW, y + boxH, bgAlpha or 0x0A0B10)
            val accent = if (entry.isSystem) HollowTheme.ACCENT_GOLD else entry.role.accentHex
            g.fill(boxX, y, boxX + 2, y + boxH, (accent and 0x00FFFFFF) or ((0xEE * alpha).toInt().shl(24)))

            g.blit(RenderPipelines.GUI_TEXTURED, iconFor(entry), boxX + 6, y + 3, 0f, 0f, 15, 15, 15, 15)

            val prefixW = font.width("$prefix: ")
            g.drawString(font, "$prefix: ", boxX + 25, y + 6, accent, true)
            val maxMsgW = (boxW - 30 - prefixW).coerceAtLeast(24)
            val clipped = if (font.width(entry.text) > maxMsgW) font.plainSubstrByWidth(entry.text, maxMsgW) + "…" else entry.text
            g.drawString(font, clipped, boxX + 25 + prefixW, y + 6, HollowTheme.TEXT_PRIMARY, true)

            y += 24
        }
    }

    fun onChatScreenRenderPre(event: ScreenEvent.Render.Pre) {
        if (event.screen !is ChatScreen) return
        val g = event.guiGraphics
        val mc = Minecraft.getInstance()
        val font = mc.font
        val sw = event.screen.width
        val sh = event.screen.height

        g.fill(0, 0, sw, sh, 0xCC06070A.toInt())

        val barW = (sw - 40).coerceAtMost(560)
        val barX = (sw - barW) / 2

        // Верхний орнамент
        g.fill(0, 0, sw, 38, 0xE60B0C12.toInt())
        g.fill(0, 38, sw, 39, HollowTheme.ACCENT_CRIMSON and 0x88FFFFFF.toInt())
        g.blit(RenderPipelines.GUI_TEXTURED, CHAT_HEADER, barX, 2, 0f, 0f, barW, 34, barW, 34)

        // Листаемый список сообщений (выше footer и поля ввода, чтобы подсказки '/' не перекрывали чат)
        val listTop = 44
        val listBottom = sh - 62
        val lineH = 22
        val maxVisible = ((listBottom - listTop) / lineH).coerceAtLeast(1)
        val total = history.size
        val maxScroll = (total - maxVisible).coerceAtLeast(0)
        scrollOffsetLines = scrollOffsetLines.coerceIn(0, maxScroll)

        val endIdx = (total - scrollOffsetLines).coerceIn(0, total)
        val startIdx = (endIdx - maxVisible).coerceAtLeast(0)

        g.enableScissor(barX, listTop, barX + barW, listBottom)
        var y = listBottom - lineH
        for (i in (endIdx - 1) downTo startIdx) {
            val entry = history[i]
            val accent = if (entry.isSystem) HollowTheme.ACCENT_GOLD else entry.role.accentHex
            g.fill(barX, y, barX + barW, y + 19, 0x6612131A)
            g.fill(barX, y, barX + 2, y + 19, accent)

            g.blit(RenderPipelines.GUI_TEXTURED, iconFor(entry), barX + 8, y + 2, 0f, 0f, 15, 15, 15, 15)

            val label = if (entry.isSystem) "[СИСТЕМА]: " else "[${entry.senderName}]: "
            val lw = font.width(label)
            g.drawString(font, label, barX + 28, y + 5, accent, true)
            val maxW = (barW - 36 - lw).coerceAtLeast(40)
            val msg = if (font.width(entry.text) > maxW) font.plainSubstrByWidth(entry.text, maxW) + "…" else entry.text
            g.drawString(font, msg, barX + 28 + lw, y + 5, HollowTheme.TEXT_PRIMARY, true)
            y -= lineH
        }
        g.disableScissor()

        // Нижний орнамент НАД полем ввода (подсказки '/' рисуются поверх в ChatScreen.render!)
        g.blit(RenderPipelines.GUI_TEXTURED, CHAT_FOOTER, barX, sh - 58, 0f, 0f, barW, 24, barW, 24)

        // Стильное поле ввода в центре снизу
        val inputY = sh - 30
        g.fill(barX, inputY, barX + barW, inputY + 22, 0xF00D0F16.toInt())
        g.fill(barX, inputY, barX + barW, inputY + 1, HollowTheme.ACCENT_CYAN and 0xAAFFFFFF.toInt())
        g.fill(barX, inputY + 21, barX + barW, inputY + 22, HollowTheme.BORDER)
        g.fill(barX, inputY, barX + 3, inputY + 22, HollowTheme.ACCENT_CYAN)
    }

    fun onChatMouseScrolled(event: ScreenEvent.MouseScrolled.Pre) {
        if (event.screen !is ChatScreen) return
        val maxScroll = (history.size - 8).coerceAtLeast(0)
        if (event.scrollDeltaY > 0) {
            scrollOffsetLines = (scrollOffsetLines + 2).coerceAtMost(maxScroll)
        } else if (event.scrollDeltaY < 0) {
            scrollOffsetLines = (scrollOffsetLines - 2).coerceAtLeast(0)
        }
        event.setCanceled(true)
    }

    private fun iconFor(entry: ChatEntry): ResourceLocation {
        if (entry.isSystem) return ICON_LOBBY
        return when (entry.role) {
            DormRole.MANIAC -> ICON_MANIAC
            DormRole.SURVIVOR -> ICON_SURVIVOR
            DormRole.SPECTATOR -> ICON_SPECTATOR
            else -> ICON_LOBBY
        }
    }
}