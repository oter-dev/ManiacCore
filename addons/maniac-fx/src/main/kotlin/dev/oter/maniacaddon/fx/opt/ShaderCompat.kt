package dev.oter.maniacaddon.fx.opt

import java.lang.reflect.Method

/**
 * Безопасное определение Iris/Oculus без жёсткой зависимости на этапе компиляции.
 * Если активен шейдерпак, отключает тяжёлые экранные оверлеи и подкручивает эмиссию под bloom.
 */
object ShaderCompat {
    private var checked = false
    private var irisApiInstance: Any? = null
    private var isShaderPackInUseMethod: Method? = null

    private var cachedInUse = false
    private var lastPollMs = 0L

    fun isShaderPackActive(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastPollMs < 1000L && checked) return cachedInUse
        lastPollMs = now

        if (!checked) {
            checked = true
            try {
                val clazz = Class.forName("net.irisshaders.iris.api.v0.IrisApi")
                val getInstance = clazz.getMethod("getInstance")
                irisApiInstance = getInstance.invoke(null)
                isShaderPackInUseMethod = clazz.getMethod("isShaderPackInUse")
            } catch (_: Throwable) {
                irisApiInstance = null
                isShaderPackInUseMethod = null
            }
        }

        val api = irisApiInstance
        val method = isShaderPackInUseMethod
        cachedInUse = if (api != null && method != null) {
            runCatching { (method.invoke(api) as? Boolean) ?: false }.getOrDefault(false)
        } else {
            false
        }
        return cachedInUse
    }
}