package dev.oter.maniacaddon.fx.render

/**
 * Запечённая таблица градиента на 256 точек — мгновенная выборка цвета без парсинга выражений.
 */
data class ColorStop(val pos: Float, val r: Float, val g: Float, val b: Float, val a: Float)

class ColorLut(stops: List<ColorStop>) {
    private val r = FloatArray(256)
    private val g = FloatArray(256)
    private val b = FloatArray(256)
    private val a = FloatArray(256)

    init {
        val sorted = stops.sortedBy { it.pos }
        for (i in 0 until 256) {
            val t = i / 255f
            var left = sorted.first()
            var right = sorted.last()
            for (s in 0 until sorted.lastIndex) {
                if (t >= sorted[s].pos && t <= sorted[s + 1].pos) {
                    left = sorted[s]
                    right = sorted[s + 1]
                    break
                }
            }
            val span = right.pos - left.pos
            val f = if (span > 1e-5f) ((t - left.pos) / span).coerceIn(0f, 1f) else 0f
            r[i] = left.r + (right.r - left.r) * f
            g[i] = left.g + (right.g - left.g) * f
            b[i] = left.b + (right.b - left.b) * f
            a[i] = left.a + (right.a - left.a) * f
        }
    }

    fun red(t: Float): Float = r[(t.coerceIn(0f, 1f) * 255f).toInt()]
    fun green(t: Float): Float = g[(t.coerceIn(0f, 1f) * 255f).toInt()]
    fun blue(t: Float): Float = b[(t.coerceIn(0f, 1f) * 255f).toInt()]
    fun alpha(t: Float): Float = a[(t.coerceIn(0f, 1f) * 255f).toInt()]
}

object LutRegistry {
    const val LUT_ABYSS_WISP = 0
    const val LUT_SOUL_WISP = 1
    const val LUT_FIRE = 2
    const val LUT_SMOKE = 3
    const val LUT_SPARK_GOLD = 4
    const val LUT_SPARK_CYAN = 5
    const val LUT_ARCANE_MOTE = 6
    const val LUT_BLOOD_MOTE = 7

    private val luts = arrayOf(
        // 0: Abyss Wisp (бело-фиолетовые искры вокруг портала)
        ColorLut(listOf(
            ColorStop(0.0f, 0.95f, 0.85f, 1.0f, 0.0f),
            ColorStop(0.18f, 0.78f, 0.55f, 1.0f, 0.92f),
            ColorStop(1.0f, 0.35f, 0.15f, 0.85f, 0.0f)
        )),
        // 1: Soul Wisp (голубые огоньки душ)
        ColorLut(listOf(
            ColorStop(0.0f, 0.6f, 0.9f, 1.0f, 0.0f),
            ColorStop(0.2f, 0.6f, 0.92f, 1.0f, 0.9f),
            ColorStop(1.0f, 0.3f, 0.5f, 0.95f, 0.0f)
        )),
        // 2: Fire
        ColorLut(listOf(
            ColorStop(0.0f, 1.0f, 0.95f, 0.7f, 1.0f),
            ColorStop(0.3f, 1.0f, 0.45f, 0.1f, 0.9f),
            ColorStop(1.0f, 0.3f, 0.05f, 0.02f, 0.0f)
        )),
        // 3: Smoke
        ColorLut(listOf(
            ColorStop(0.0f, 0.25f, 0.23f, 0.24f, 0.0f),
            ColorStop(0.12f, 0.25f, 0.23f, 0.24f, 0.65f),
            ColorStop(1.0f, 0.32f, 0.32f, 0.34f, 0.0f)
        )),
        // 4: Spark Gold
        ColorLut(listOf(
            ColorStop(0.0f, 1.0f, 0.92f, 0.55f, 1.0f),
            ColorStop(1.0f, 0.9f, 0.35f, 0.08f, 0.0f)
        )),
        // 5: Spark Cyan (молнии и генераторы)
        ColorLut(listOf(
            ColorStop(0.0f, 0.80f, 0.92f, 1.0f, 1.0f),
            ColorStop(1.0f, 0.45f, 0.72f, 1.0f, 0.0f)
        )),
        // 6: Arcane Mote
        ColorLut(listOf(
            ColorStop(0.0f, 0.4f, 0.75f, 1.0f, 0.0f),
            ColorStop(0.2f, 0.4f, 0.80f, 1.0f, 0.95f),
            ColorStop(1.0f, 0.2f, 0.55f, 1.0f, 0.0f)
        )),
        // 7: Blood Mote (для роли Маньяка)
        ColorLut(listOf(
            ColorStop(0.0f, 1.0f, 0.25f, 0.25f, 0.0f),
            ColorStop(0.2f, 0.95f, 0.10f, 0.15f, 0.9f),
            ColorStop(1.0f, 0.45f, 0.02f, 0.05f, 0.0f)
        ))
    )

    fun get(id: Int): ColorLut = luts[id.coerceIn(0, luts.lastIndex)]
}