package dev.oter.maniacaddon.emotes.client

import dev.oter.maniacaddon.emotes.content.OterAnimations
import dev.oter.maniacaddon.emotes.engine.AnimationClip
import dev.oter.maniacaddon.emotes.engine.EasingCurve
import dev.oter.maniacaddon.emotes.engine.Keyframe
import dev.oter.maniacaddon.emotes.math.BoneTransform
import dev.oter.maniaccore.common.utils.math.Vec3f
import dev.oter.maniacaddon.emotes.rig.BoneId
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.joml.Quaternionf
import org.joml.Vector3f
import java.util.EnumMap
import kotlin.math.PI
import kotlin.math.abs

class OterAnimationEditorScreen(private val parent: Screen?) : Screen(Component.literal("OterEmotes Studio")) {

    companion object {
        @Volatile
        var activeEditor: OterAnimationEditorScreen? = null
            private set
    }

    private enum class TransformMode(val title: String) {
        ROTATE("ВРАЩ."),
        OFFSET("СДВИГ"),
        SCALE("РАЗМЕР")
    }

    private val editableBones = listOf(
        BoneId.PELVIS to "ТАЗ",
        BoneId.TORSO to "ТОРС",
        BoneId.HEAD to "ГОЛОВА",
        BoneId.RIGHT_UPPER_ARM to "П.ПЛЕЧО",
        BoneId.RIGHT_FOREARM to "П.ПРЕДПЛ.",
        BoneId.LEFT_UPPER_ARM to "Л.ПЛЕЧО",
        BoneId.LEFT_FOREARM to "Л.ПРЕДПЛ.",
        BoneId.RIGHT_THIGH to "П.БЕДРО",
        BoneId.RIGHT_SHIN to "П.ГОЛЕНЬ",
        BoneId.LEFT_THIGH to "Л.БЕДРО",
        BoneId.LEFT_SHIN to "Л.ГОЛЕНЬ"
    )

    private var clipIds: List<String> = emptyList()
    private var selectedClipId: String = "greet"
    private var selectedBone: BoneId = BoneId.RIGHT_UPPER_ARM
    private var mode = TransformMode.ROTATE

    private var timeSec: Float = 0.36f
    private var isPlaying: Boolean = false
    private var lastFrameNs: Long = System.nanoTime()

    private var orbitYaw: Float = 25f
    private var orbitPitch: Float = -10f
    private var zoom: Float = 1.15f
    private var draggingViewport = false
    private var draggingTimeline = false

    // Живой тест биомеханики прямо внутри 3D-студии
    var previewBiomechanics: Boolean = false
        private set
    var simLoad: Float = 0.0f
        private set
    var simStamina: Float = 1.0f
        private set
    var simSpeed: Float = 0.0f
        private set

    private var axisSliderX: EdSlider? = null
    private var axisSliderY: EdSlider? = null
    private var axisSliderZ: EdSlider? = null

    private var copiedBonePose: BoneTransform? = null
    private var statusToast: String = ""
    private var toastUntilMs: Long = 0L

    private val tempPose = EnumMap<BoneId, BoneTransform>(BoneId::class.java)

    private fun currentClip(): AnimationClip =
        OterAnimations.clips[selectedClipId] ?: OterAnimations.clips.values.first()

    override fun init() {
        activeEditor = this
        clipIds = OterAnimations.clips.keys.toList()
        if (!OterAnimations.clips.containsKey(selectedClipId) && clipIds.isNotEmpty()) {
            selectedClipId = clipIds.first()
        }
        val clip = currentClip()
        timeSec = timeSec.coerceIn(0f, clip.durationSec.coerceAtLeast(0.1f))

        // Верхняя панель
        addRenderableWidget(EdBtn(width - 96, 6, 88, 22, "ЗАКРЫТЬ") { onClose() })
        addRenderableWidget(EdBtn(width - 200, 6, 98, 22, "СОХРАНИТЬ", accent = true) {
            OterAnimations.saveToDisk()
            showToast("Сохранено в maniaccore/oter_emotes.json")
        })
        addRenderableWidget(EdBtn(width - 306, 6, 100, 22, "СБРОС ВСЕХ") {
            OterAnimations.resetToDefaults(saveDisk = true)
            clipIds = OterAnimations.clips.keys.toList()
            selectedClipId = clipIds.first()
            timeSec = 0f
            rebuild()
            showToast("Сброшено к стандартным")
        })

        // Левая панель: выбор клипа и костей
        val lx = 8
        addRenderableWidget(EdBtn(lx, 40, 28, 22, "<") { cycleClip(-1) })
        addRenderableWidget(EdBtn(lx + 124, 40, 28, 22, ">") { cycleClip(1) })
        addRenderableWidget(EdBtn(lx, 66, 104, 20, "+ НОВАЯ") {
            val created = OterAnimations.createCustomClip()
            clipIds = OterAnimations.clips.keys.toList()
            selectedClipId = created.id
            timeSec = 0f
            isPlaying = false
            rebuild()
            showToast("Создана ${created.id}")
        })
        addRenderableWidget(EdBtn(lx + 108, 66, 44, 20, "УД.") {
            if (OterAnimations.deleteCustomClip(selectedClipId)) {
                clipIds = OterAnimations.clips.keys.toList()
                selectedClipId = clipIds.firstOrNull() ?: "greet"
                timeSec = 0f
                rebuild()
                showToast("Пользовательский клип удалён")
            } else {
                showToast("Удалять можно только custom_*")
            }
        })

        var by = 94
        val boneBottom = height - 86
        for ((bone, label) in editableBones) {
            if (by + 20 > boneBottom) break
            addRenderableWidget(EdBtn(lx, by, 152, 19, label, active = (selectedBone == bone)) {
                selectedBone = bone
                rebuild()
            })
            by += 21
        }

        // Правая панель: режим (Вращение / Сдвиг / Размер), слайдеры XYZ и биомех-тест
        val rx = width - 196
        val rw = 188
        val tabW = 60
        for (i in TransformMode.entries.indices) {
            val tm = TransformMode.entries[i]
            addRenderableWidget(EdBtn(rx + i * (tabW + 4), 40, tabW, 22, tm.title, active = (mode == tm)) {
                mode = tm
                rebuild()
            })
        }

        val curTr = getEditableBoneTransform(selectedBone)
        when (mode) {
            TransformMode.ROTATE -> {
                axisSliderX = addAxisSlider(rx, 70, rw, "X", curTr.rotDeg.x, -180f, 180f, "°") { v ->
                    updateBoneTransform { tr -> tr.copy(rotDeg = tr.rotDeg.copy(x = v)) }
                }
                axisSliderY = addAxisSlider(rx, 98, rw, "Y", curTr.rotDeg.y, -180f, 180f, "°") { v ->
                    updateBoneTransform { tr -> tr.copy(rotDeg = tr.rotDeg.copy(y = v)) }
                }
                axisSliderZ = addAxisSlider(rx, 126, rw, "Z", curTr.rotDeg.z, -180f, 180f, "°") { v ->
                    updateBoneTransform { tr -> tr.copy(rotDeg = tr.rotDeg.copy(z = v)) }
                }
            }
            TransformMode.OFFSET -> {
                axisSliderX = addAxisSlider(rx, 70, rw, "X", curTr.offsetPx.x, -8f, 8f, "px") { v ->
                    updateBoneTransform { tr -> tr.copy(offsetPx = tr.offsetPx.copy(x = v)) }
                }
                axisSliderY = addAxisSlider(rx, 98, rw, "Y", curTr.offsetPx.y, -8f, 8f, "px") { v ->
                    updateBoneTransform { tr -> tr.copy(offsetPx = tr.offsetPx.copy(y = v)) }
                }
                axisSliderZ = addAxisSlider(rx, 126, rw, "Z", curTr.offsetPx.z, -8f, 8f, "px") { v ->
                    updateBoneTransform { tr -> tr.copy(offsetPx = tr.offsetPx.copy(z = v)) }
                }
            }
            TransformMode.SCALE -> {
                axisSliderX = addAxisSlider(rx, 70, rw, "X", curTr.scale.x, 0.25f, 2.25f, "x") { v ->
                    updateBoneTransform { tr -> tr.copy(scale = tr.scale.copy(x = v)) }
                }
                axisSliderY = addAxisSlider(rx, 98, rw, "Y", curTr.scale.y, 0.25f, 2.25f, "x") { v ->
                    updateBoneTransform { tr -> tr.copy(scale = tr.scale.copy(y = v)) }
                }
                axisSliderZ = addAxisSlider(rx, 126, rw, "Z", curTr.scale.z, 0.25f, 2.25f, "x") { v ->
                    updateBoneTransform { tr -> tr.copy(scale = tr.scale.copy(z = v)) }
                }
            }
        }

        addRenderableWidget(EdBtn(rx, 156, 62, 20, "СБРОС") {
            updateBoneTransform { BoneTransform.IDENTITY }
            rebuild()
        })
        addRenderableWidget(EdBtn(rx + 66, 156, 40, 20, "КОП.") {
            copiedBonePose = getEditableBoneTransform(selectedBone)
            showToast("Поза кости скопирована")
        })
        addRenderableWidget(EdBtn(rx + 110, 156, 40, 20, "ВСТ.") {
            copiedBonePose?.let { c ->
                updateBoneTransform { c }
                rebuild()
            }
        })
        addRenderableWidget(EdBtn(rx + 154, 156, 34, 20, "Л↔П") {
            mirrorLeftRightCurrentFrame()
            rebuild()
            showToast("Поза отзеркалена Л↔П")
        })

        // Параметры клипа
        addAxisSlider(rx, 184, rw, "ДЛИТ.", clip.durationSec, 0.5f, 6.0f, "с") { v ->
            clip.durationSec = v.coerceAtLeast(0.5f)
            if (timeSec > clip.durationSec) timeSec = clip.durationSec
        }
        addRenderableWidget(EdBtn(rx, 212, 92, 20, if (clip.loop) "ЦИКЛ: ВКЛ" else "ЦИКЛ: ВЫКЛ", active = clip.loop) {
            clip.loop = !clip.loop
            rebuild()
        })
        addRenderableWidget(EdBtn(rx + 96, 212, 92, 20, if (clip.upperBodyOnly) "ТОЛЬКО ВЕРХ" else "ВСЁ ТЕЛО", active = !clip.upperBodyOnly) {
            clip.upperBodyOnly = !clip.upperBodyOnly
            rebuild()
        })

        val curKf = findClosestKeyframe(clip, timeSec, 0.08f)
        val easeName = curKf?.easing?.name?.take(8) ?: "SMOOTH"
        addRenderableWidget(EdBtn(rx, 236, rw, 20, "КРИВАЯ: $easeName") {
            val targetKf = ensureKeyframeAt(clip, timeSec)
            val all = EasingCurve.entries
            targetKf.easing = all[(targetKf.easing.ordinal + 1) % all.size]
            rebuild()
        })

        // Блок симуляции живого веса и усталости
        addRenderableWidget(EdBtn(rx, 266, rw, 20, if (previewBiomechanics) "БИОМЕХ-ТЕСТ: ВКЛ" else "БИОМЕХ-ТЕСТ: ВЫКЛ", accent = previewBiomechanics) {
            previewBiomechanics = !previewBiomechanics
            rebuild()
        })
        if (previewBiomechanics && height >= 360) {
            addAxisSlider(rx, 290, rw, "ГРУЗ", simLoad * 100f, 0f, 120f, "%") { v -> simLoad = v / 100f }
            addAxisSlider(rx, 314, rw, "СТАМИНА", simStamina * 100f, 0f, 100f, "%") { v -> simStamina = v / 100f }
            addAxisSlider(rx, 338, rw, "СКОРОСТЬ", simSpeed * 100f, 0f, 100f, "%") { v -> simSpeed = v / 100f }
        }

        // Нижняя панель таймлайна
        val ty = height - 74
        addRenderableWidget(EdBtn(8, ty, 66, 22, if (isPlaying) "ПАУЗА" else "PLAY", accent = isPlaying) {
            isPlaying = !isPlaying
            lastFrameNs = System.nanoTime()
            rebuild()
        })
        addRenderableWidget(EdBtn(78, ty, 68, 22, "+ КАДР") {
            ensureKeyframeAt(clip, timeSec)
            showToast("Кадр на ${String.format("%.2f", timeSec)}с")
        })
        addRenderableWidget(EdBtn(150, ty, 68, 22, "- КАДР") {
            val kf = findClosestKeyframe(clip, timeSec, 0.08f)
            if (kf != null && clip.keyframes.size > 1) {
                clip.keyframes.remove(kf)
                showToast("Кадр удалён")
            }
        })
    }

    private fun cycleClip(dir: Int) {
        if (clipIds.isEmpty()) return
        val idx = clipIds.indexOf(selectedClipId).coerceAtLeast(0)
        selectedClipId = clipIds[(idx + dir + clipIds.size) % clipIds.size]
        timeSec = 0f
        isPlaying = false
        rebuild()
    }

    private fun mirrorLeftRightCurrentFrame() {
        val clip = currentClip()
        val kf = ensureKeyframeAt(clip, timeSec)
        fun swapPair(a: BoneId, b: BoneId) {
            val ta = kf.bones[a] ?: BoneTransform.IDENTITY
            val tb = kf.bones[b] ?: BoneTransform.IDENTITY
            val newA = tb.copy(
                offsetPx = Vec3f(-tb.offsetPx.x, tb.offsetPx.y, tb.offsetPx.z),
                rotDeg = Vec3f(tb.rotDeg.x, -tb.rotDeg.y, -tb.rotDeg.z),
                quatOverride = null
            )
            val newB = ta.copy(
                offsetPx = Vec3f(-ta.offsetPx.x, ta.offsetPx.y, ta.offsetPx.z),
                rotDeg = Vec3f(ta.rotDeg.x, -ta.rotDeg.y, -ta.rotDeg.z),
                quatOverride = null
            )
            if (newA == BoneTransform.IDENTITY) kf.bones.remove(a) else kf.bones[a] = newA
            if (newB == BoneTransform.IDENTITY) kf.bones.remove(b) else kf.bones[b] = newB
        }
        swapPair(BoneId.RIGHT_UPPER_ARM, BoneId.LEFT_UPPER_ARM)
        swapPair(BoneId.RIGHT_FOREARM, BoneId.LEFT_FOREARM)
        swapPair(BoneId.RIGHT_THIGH, BoneId.LEFT_THIGH)
        swapPair(BoneId.RIGHT_SHIN, BoneId.LEFT_SHIN)
    }

    private fun addAxisSlider(
        x: Int,
        y: Int,
        w: Int,
        label: String,
        current: Float,
        min: Float,
        max: Float,
        unit: String,
        onChange: (Float) -> Unit
    ): EdSlider {
        val norm = ((current - min) / (max - min)).toDouble().coerceIn(0.0, 1.0)
        val slider = EdSlider(x, y, w, 21, norm, { n ->
            val v = min + (n.toFloat() * (max - min))
            String.format("%s: %.2f%s", label, v, unit)
        }) { n ->
            val v = min + (n.toFloat() * (max - min))
            onChange(v)
        }
        addRenderableWidget(slider)
        return slider
    }

    private fun syncSlidersToPlayhead() {
        val tr = getEditableBoneTransform(selectedBone)
        when (mode) {
            TransformMode.ROTATE -> {
                axisSliderX?.setDisplayValue(((tr.rotDeg.x + 180f) / 360f).toDouble())
                axisSliderY?.setDisplayValue(((tr.rotDeg.y + 180f) / 360f).toDouble())
                axisSliderZ?.setDisplayValue(((tr.rotDeg.z + 180f) / 360f).toDouble())
            }
            TransformMode.OFFSET -> {
                axisSliderX?.setDisplayValue(((tr.offsetPx.x + 8f) / 16f).toDouble())
                axisSliderY?.setDisplayValue(((tr.offsetPx.y + 8f) / 16f).toDouble())
                axisSliderZ?.setDisplayValue(((tr.offsetPx.z + 8f) / 16f).toDouble())
            }
            TransformMode.SCALE -> {
                axisSliderX?.setDisplayValue(((tr.scale.x - 0.25f) / 2.0f).toDouble())
                axisSliderY?.setDisplayValue(((tr.scale.y - 0.25f) / 2.0f).toDouble())
                axisSliderZ?.setDisplayValue(((tr.scale.z - 0.25f) / 2.0f).toDouble())
            }
        }
    }

    private fun getEditableBoneTransform(bone: BoneId): BoneTransform {
        evaluateCurrentPose()
        return tempPose[bone] ?: BoneTransform.IDENTITY
    }

    private fun updateBoneTransform(mutator: (BoneTransform) -> BoneTransform) {
        val clip = currentClip()
        val kf = ensureKeyframeAt(clip, timeSec)
        val cur = kf.bones[selectedBone] ?: getEditableBoneTransform(selectedBone)
        kf.bones[selectedBone] = mutator(cur)
    }

    private fun ensureKeyframeAt(clip: AnimationClip, t: Float): Keyframe {
        findClosestKeyframe(clip, t, 0.06f)?.let { return it }
        evaluateCurrentPose()
        val copyMap = EnumMap<BoneId, BoneTransform>(BoneId::class.java)
        for ((b, tr) in tempPose) {
            if (tr != BoneTransform.IDENTITY) copyMap[b] = tr.copy(quatOverride = null)
        }
        val newKf = Keyframe((t * 100f).toInt() / 100f, copyMap, EasingCurve.SMOOTHSTEP)
        clip.keyframes.add(newKf)
        clip.keyframes.sortBy { it.timeSec }
        return newKf
    }

    private fun findClosestKeyframe(clip: AnimationClip, t: Float, tol: Float): Keyframe? =
        clip.keyframes.minByOrNull { abs(it.timeSec - t) }?.takeIf { abs(it.timeSec - t) <= tol }

    fun evaluateCurrentPose(): EnumMap<BoneId, BoneTransform> {
        for (b in BoneId.entries) tempPose[b] = BoneTransform.IDENTITY
        currentClip().sample(timeSec, tempPose)
        return tempPose
    }

    private fun showToast(msg: String) {
        statusToast = msg
        toastUntilMs = System.currentTimeMillis() + 2600L
    }

    private fun rebuild() {
        clearWidgets()
        init()
    }

    private fun tlX1() = 226
    private fun tlX2() = width - 14
    private fun tlY() = height - 42

    override fun renderBackground(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        g.fill(0, 0, width, height, 0xFF07080C.toInt())

        g.fill(0, 0, width, 34, 0xFF0E1016.toInt())
        g.fill(0, 34, width, 35, 0xFF212430.toInt())

        g.fill(0, 35, 166, height - 80, 0xFF0B0C11.toInt())
        g.fill(166, 35, 167, height - 80, 0xFF212430.toInt())

        g.fill(width - 204, 35, width, height - 80, 0xFF0B0C11.toInt())
        g.fill(width - 204, 35, width - 203, height - 80, 0xFF212430.toInt())

        g.fill(0, height - 80, width, height, 0xFF0E1016.toInt())
        g.fill(0, height - 80, width, height - 79, 0xFF212430.toInt())
    }

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        val nowNs = System.nanoTime()
        val dt = ((nowNs - lastFrameNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
        lastFrameNs = nowNs

        val clip = currentClip()
        if (isPlaying) {
            timeSec += dt
            if (timeSec > clip.durationSec) {
                timeSec = if (clip.loop) 0f else {
                    isPlaying = false
                    clip.durationSec
                }
                if (!isPlaying) rebuild()
            }
            syncSlidersToPlayhead()
        }

        renderBackground(g, mouseX, mouseY, partialTick)

        g.drawString(font, "OTEREMOTES STUDIO // 3D БИОМЕХ-РЕДАКТОР", 12, 13, 0xFFF4F5F8.toInt(), false)
        val clipTitle = OterAnimations.builtinTitles[clip.id] ?: clip.id.uppercase()
        g.drawCenteredString(font, clipTitle, 84, 47, 0xFFFF2E54.toInt())

        val vx1 = 170
        val vy1 = 38
        val vx2 = width - 208
        val vy2 = height - 84
        val floorY = vy1 + ((vy2 - vy1) * 0.78f).toInt()
        g.fill(vx1 + 24, floorY, vx2 - 24, floorY + 1, 0xFF232736.toInt())
        g.drawString(
            font,
            "ЛКМ: ВРАЩАТЬ  •  КОЛЕСО: ЗУМ  •  КОСТЬ: ${selectedBone.name}",
            vx1 + 10, vy1 + 6, 0xFF7D8399.toInt(), false
        )

        val player = Minecraft.getInstance().player
        if (player != null) {
            val bodyRot = Quaternionf()
                .rotateZ(PI.toFloat())
                .rotateX(Math.toRadians(orbitPitch.toDouble()).toFloat())
                .rotateY(Math.toRadians((180.0 + orbitYaw)).toFloat())

            g.enableScissor(vx1, vy1, vx2, vy2)
            runCatching {
                InventoryScreen.renderEntityInInventory(
                    g,
                    vx1, vy1, vx2, vy2,
                    58f * zoom,
                    Vector3f(0f, player.bbHeight / 2f + 0.05f, 0f),
                    bodyRot,
                    Quaternionf(),
                    player
                )
            }
            g.disableScissor()
        }

        val tx1 = tlX1()
        val tx2 = tlX2()
        val ty = tlY()
        val tw = (tx2 - tx1).coerceAtLeast(20)
        val dur = clip.durationSec.coerceAtLeast(0.1f)

        g.fill(tx1, ty + 8, tx2, ty + 14, 0xFF1A1D28.toInt())
        val curX = tx1 + ((timeSec / dur).coerceIn(0f, 1f) * tw).toInt()
        g.fill(tx1, ty + 8, curX, ty + 14, 0xFF4A1624.toInt())

        for (kf in clip.keyframes) {
            val kx = tx1 + ((kf.timeSec / dur).coerceIn(0f, 1f) * tw).toInt()
            val selected = abs(kf.timeSec - timeSec) <= 0.05f
            g.fill(kx - 3, ty + 5, kx + 3, ty + 17, if (selected) 0xFFFF2E54.toInt() else 0xFFD4D8E4.toInt())
        }
        g.fill(curX - 1, ty + 2, curX + 1, ty + 20, 0xFFFF2E54.toInt())
        g.drawString(font, String.format("%.2fс / %.2fс", timeSec, dur), 10, ty + 7, 0xFFD4D8E4.toInt(), false)

        if (System.currentTimeMillis() < toastUntilMs && statusToast.isNotEmpty()) {
            g.drawString(font, statusToast, 226, height - 70, 0xFF4ADE80.toInt(), false)
        }

        super.render(g, mouseX, mouseY, partialTick)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (super.mouseClicked(event, doubleClick)) return true
        val mx = event.x()
        val my = event.y()
        if (event.button() == 0) {
            if (mx >= tlX1() - 6 && mx <= tlX2() + 6 && my >= tlY() - 6 && my <= tlY() + 26) {
                draggingTimeline = true
                scrubTimeline(mx)
                return true
            }
            if (mx >= 170 && mx <= width - 208 && my >= 38 && my <= height - 84) {
                draggingViewport = true
                return true
            }
        }
        return false
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        if (draggingTimeline) {
            scrubTimeline(event.x())
            return true
        }
        if (draggingViewport) {
            orbitYaw = (orbitYaw + (dragX * 1.4).toFloat()) % 360f
            orbitPitch = (orbitPitch + (dragY * 0.9).toFloat()).coerceIn(-55f, 55f)
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        draggingViewport = false
        draggingTimeline = false
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (mouseX >= 170 && mouseX <= width - 208 && mouseY >= 38 && mouseY <= height - 84) {
            zoom = (zoom + (scrollY * 0.12).toFloat()).coerceIn(0.55f, 2.2f)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)
    }

    private fun scrubTimeline(mx: Double) {
        isPlaying = false
        val tx1 = tlX1()
        val tw = (tlX2() - tx1).coerceAtLeast(1)
        val norm = ((mx - tx1) / tw).toFloat().coerceIn(0f, 1f)
        timeSec = norm * currentClip().durationSec
        syncSlidersToPlayhead()
    }

    override fun onClose() {
        activeEditor = null
        minecraft?.setScreen(parent)
    }

    override fun isPauseScreen(): Boolean = false

    private class EdBtn(
        x: Int, y: Int, w: Int, h: Int,
        private val txt: String,
        private val active: Boolean = false,
        private val accent: Boolean = false,
        onClick: () -> Unit
    ) : Button(x, y, w, h, Component.literal(txt), { _ -> onClick() }, DEFAULT_NARRATION) {

        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val hover = isHoveredOrFocused
            val bg = when {
                accent || active -> if (hover) 0xFF2B121B.toInt() else 0xFF1E1118.toInt()
                hover -> 0xFF191C28.toInt()
                else -> 0xFF12141C.toInt()
            }
            val border = if (hover || accent || active) 0xFFFF2E54.toInt() else 0xFF212430.toInt()
            g.fill(x, y, x + width, y + height, bg)
            g.fill(x, y, x + width, y + 1, border)
            g.fill(x, y + height - 1, x + width, y + height, border)
            g.fill(x, y, x + 1, y + height, border)
            g.fill(x + width - 1, y, x + width, y + height, border)
            g.drawCenteredString(
                Minecraft.getInstance().font,
                txt,
                x + width / 2,
                y + (height - 8) / 2,
                if (hover || active || accent) 0xFFF4F5F8.toInt() else 0xFFD4D8E4.toInt()
            )
        }
    }

    private class EdSlider(
        x: Int, y: Int, w: Int, h: Int,
        initialNorm: Double,
        private val fmt: (Double) -> String,
        private val onApply: (Double) -> Unit
    ) : AbstractSliderButton(x, y, w, h, Component.empty(), initialNorm.coerceIn(0.0, 1.0)) {

        init {
            updateMessage()
        }

        fun setDisplayValue(norm: Double) {
            this.value = norm.coerceIn(0.0, 1.0)
            updateMessage()
        }

        override fun updateMessage() {
            message = Component.literal(fmt(value))
        }

        override fun applyValue() {
            onApply(value)
        }

        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            val border = if (isHoveredOrFocused) 0xFFFF2E54.toInt() else 0xFF212430.toInt()
            g.fill(x, y, x + width, y + height, 0xFF12141C.toInt())
            g.fill(x, y, x + width, y + 1, border)
            g.fill(x, y + height - 1, x + width, y + height, border)
            g.fill(x, y, x + 1, y + height, border)
            g.fill(x + width - 1, y, x + width, y + height, border)

            val fillW = ((width - 4) * value).toInt().coerceIn(0, width - 4)
            g.fill(x + 2, y + height - 4, x + 2 + fillW, y + height - 2, 0xFFFF2E54.toInt())
            g.drawCenteredString(
                Minecraft.getInstance().font,
                fmt(value),
                x + width / 2,
                y + (height - 10) / 2,
                0xFFF4F5F8.toInt()
            )
        }
    }
}