package dev.oter.maniacgameplay.item

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.oter.maniaccore.api.ui.ButtonVariant
import dev.oter.maniaccore.api.ui.HollowTheme
import dev.oter.maniaccore.client.ui.CanvasUiRenderer
import dev.oter.maniacgameplay.ManiacGameplay
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.PlayerFaceRenderer
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import java.util.UUID
import kotlin.random.Random

data class StudentIdData(
    val victimUuid: String,
    val nickname: String,
    val fullName: String,
    val birthDate: String,
    val faculty: String,
    val room: String,
    val ticketNumber: String,
    val statusStamp: String
)

class StudentIdItem(properties: Properties) : Item(properties) {
    companion object {
        private val gson = Gson()
        private val FIRST_NAMES = listOf("Алексей", "Дмитрий", "Артём", "Никита", "Максим", "Егор", "Илья")
        private val LAST_NAMES = listOf("Сокол■в", "Мороз■в", "Волк■в", "Лебед■в", "Ковал■в", "Громов")

        fun createForPlayer(victim: ServerPlayer, status: String = "ВЫБЫЛ"): ItemStack {
            val stack = ItemStack(ManiacGameplay.STUDENT_ID.get())
            val day = Random.nextInt(1, 28).toString().padStart(2, '0')
            val month = Random.nextInt(1, 12)
            val year = Random.nextInt(2002, 2006)
            val fullName = "${LAST_NAMES.random()} ${FIRST_NAMES.random().first()}. ■."
            val birth = "$day.${month.toString().first()}■.${year / 10}■"
            val room = "Комн. ${Random.nextInt(101, 419)}"
            val ticket = "#04-${Random.nextInt(1000, 9999)}"

            val json = JsonObject().apply {
                addProperty("victimUuid", victim.stringUUID)
                addProperty("nickname", victim.name.string)
                addProperty("fullName", fullName)
                addProperty("birthDate", birth)
                addProperty("faculty", "Фак-т прикладной магии")
                addProperty("room", room)
                addProperty("ticketNumber", ticket)
                addProperty("statusStamp", status)
            }
            stack.set(ManiacGameplay.STUDENT_ID_DATA.get(), gson.toJson(json))
            return stack
        }

        fun readData(stack: ItemStack): StudentIdData {
            val raw = stack.get(ManiacGameplay.STUDENT_ID_DATA.get())
            if (raw.isNullOrBlank()) {
                return StudentIdData(
                    victimUuid = "",
                    nickname = "Неизвестный",
                    fullName = "■■■ов А. ■.",
                    birthDate = "■■.0■.200■",
                    faculty = "Факультет стёрт",
                    room = "Комн. 40■",
                    ticketNumber = "#04-0000",
                    statusStamp = "УТЕРЯН"
                )
            }
            return runCatching {
                val obj = JsonParser.parseString(raw).asJsonObject
                StudentIdData(
                    victimUuid = obj.get("victimUuid")?.asString.orEmpty(),
                    nickname = obj.get("nickname")?.asString ?: "Неизвестный",
                    fullName = obj.get("fullName")?.asString ?: "■■■",
                    birthDate = obj.get("birthDate")?.asString ?: "■■.■■.200■",
                    faculty = obj.get("faculty")?.asString ?: "Общежитие №4",
                    room = obj.get("room")?.asString ?: "Комн. ???",
                    ticketNumber = obj.get("ticketNumber")?.asString ?: "#04-????",
                    statusStamp = obj.get("statusStamp")?.asString ?: "ВЫБЫЛ"
                )
            }.getOrElse {
                StudentIdData("", "Ошибка", "■■■", "■■.■■", "—", "—", "#0000", "ПОВРЕЖДЁН")
            }
        }
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        if (level.isClientSide) {
            val data = readData(stack)
            Minecraft.getInstance().execute {
                Minecraft.getInstance().setScreen(StudentIdScreen(data))
            }
        }
        return InteractionResult.SUCCESS
    }
}

class StudentIdScreen(private val data: StudentIdData) : Screen(Component.literal("Студенческий билет")) {
    companion object {
        private val TEX_OPEN = ResourceLocation.fromNamespaceAndPath(ManiacGameplay.MOD_ID, "textures/gui/student_id_open.png")
        private val TEX_COVER = ResourceLocation.fromNamespaceAndPath(ManiacGameplay.MOD_ID, "textures/gui/student_id_cover.png")
    }

    private val ui = CanvasUiRenderer()
    private var showCover = false

    override fun renderBackground(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        guiGraphics.fill(0, 0, width, height, 0xB8040406.toInt())
    }

    override fun render(guiGraphics: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        renderBackground(guiGraphics, mouseX, mouseY, partialTick)
        val mc = Minecraft.getInstance()
        if (showCover) {
            renderCoverPage(guiGraphics, mc, mouseX, mouseY, partialTick)
        } else {
            renderOpenSpread(guiGraphics, mc, mouseX, mouseY, partialTick)
        }
    }

    private fun renderOpenSpread(g: GuiGraphics, mc: Minecraft, mouseX: Int, mouseY: Int, partialTick: Float) {
        // Точный размер student_id_open.png: 320x200
        val w = 320
        val h = 200
        val x = (width - w) / 2
        val y = (height - h) / 2 - 10

        ui.beginFrame(g, mc.font, x, y, w, h, mouseX, mouseY, partialTick, 0f)
        g.blit(RenderPipelines.GUI_TEXTURED, TEX_OPEN, x, y, 0f, 0f, w, h, w, h)

        // ЛЕВАЯ СТРАНИЦА: Фото чётко внутри тёмной рамки (x+24..76, y+34..86)
        val photoPlayer = runCatching {
            val uuid = UUID.fromString(data.victimUuid)
            mc.level?.getPlayerByUUID(uuid) as? net.minecraft.client.player.AbstractClientPlayer
        }.getOrNull() ?: mc.player
        if (photoPlayer != null) {
            runCatching {
                PlayerFaceRenderer.draw(g, photoPlayer.skin, x + 28, y + 38, 44)
            }
        }
        // Небольшая синяя печать в уголке фото
        ui.outlineRect(x + 54, y + 72, 26, 12, 0x331D4ED8, 0xAA1E40AF.toInt(), 1)
        ui.text("ОБЩ.4", x + 56, y + 74, 0xDD1E3A8A.toInt())

        // Три строки справа от фото (выровнены ровно по линиям на твоей текстуре!)
        ui.text(data.ticketNumber, x + 84, y + 37, 0xFF5A4938.toInt())
        ui.textClipped(data.nickname, x + 84, y + 51, 66, 0xFF1A1410.toInt())
        ui.textClipped(data.fullName, x + 84, y + 66, 66, 0xFF1A1410.toInt())

        // Четыре нижние строки слева (ровно над линиями y = 104, 122, 140, 158)
        ui.text("Д.Р.: ${data.birthDate}", x + 24, y + 97, 0xFF2B2118.toInt())
        g.fill(x + 62, y + 97, x + 94, y + 105, 0x55221B16) // Чернильная затёртость
        ui.text("ПРОПИСКА: ${data.room}", x + 24, y + 115, 0xFF3E3024.toInt())
        ui.text("ГРУППА: ИТ-24■", x + 24, y + 133, 0xFF3E3024.toInt())
        ui.text("ПОДПИСЬ: ~~~~~~~", x + 24, y + 151, 0xFF6B5A49.toInt())

        // ПРАВАЯ СТРАНИЦА: 4 верхние строки (ровно над линиями текстуры!)
        val rx = x + 178
        ui.text("СТУДЕНЧЕСКИЙ БИЛЕТ", rx, y + 31, 0xFF2B2118.toInt())
        ui.textClipped(data.faculty, rx, y + 47, 122, 0xFF1A1410.toInt())
        ui.text("ДОПУСК: НОЧНАЯ СМЕНА", rx, y + 63, 0xFF3E3024.toInt())
        ui.text("КОМЕНДАНТ: ПОДПИСАНО", rx, y + 79, 0xFF5A4938.toInt())

        // Штамп строго по центру готовой пунктирной рамки на твоей текстуре!
        ui.textCentered(data.statusStamp, x + 236, y + 127, 0xFF991B1B.toInt())

        // Кнопки аккуратно ПОД документом (не закрывают бумагу!)
        val btnY = y + h + 8
        ui.button("sid:cover", "← Закрыть обложку", x, btnY, 140, 22, ButtonVariant.SECONDARY) {
            showCover = true
        }
        ui.button("sid:close", "Убрать билет", x + w - 110, btnY, 110, 22, ButtonVariant.DANGER) {
            onClose()
        }
    }

    private fun renderCoverPage(g: GuiGraphics, mc: Minecraft, mouseX: Int, mouseY: Int, partialTick: Float) {
        // Точный размер student_id_cover.png: 170x210 (текст уже нарисован на самой обложке!)
        val w = 170
        val h = 210
        val x = (width - w) / 2
        val y = (height - h) / 2 - 12

        ui.beginFrame(g, mc.font, x, y, w, h, mouseX, mouseY, partialTick, 0f)
        g.blit(RenderPipelines.GUI_TEXTURED, TEX_COVER, x, y, 0f, 0f, w, h, w, h)

        // Выводим только динамический номер билета ниже надписи «ОБЩЕЖИТИЕ №4»
        ui.textCentered(data.ticketNumber, x + w / 2 + 4, y + 174, 0xFFE5C158.toInt(), shadow = true)

        val btnY = y + h + 8
        ui.button("sid:open", "Открыть разворот →", x, btnY, 114, 22, ButtonVariant.PRIMARY) {
            showCover = false
        }
        ui.button("sid:close2", "Убрать", x + w - 52, btnY, 52, 22, ButtonVariant.DANGER) {
            onClose()
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == 0 && ui.handleClick(event.x(), event.y())) return true
        return super.mouseClicked(event, doubleClick)
    }

    override fun isPauseScreen(): Boolean = false
}