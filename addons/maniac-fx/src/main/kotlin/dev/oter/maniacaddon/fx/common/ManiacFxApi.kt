package dev.oter.maniacaddon.fx.common

/**
 * Публичное API библиотеки ManiacFX для других аддонов (магазин, косметика, способности).
 * Подключите depends=maniac-fx в plugin.properties вашего аддона.
 */
object ManiacFxApi {
    interface RuntimeBridge {
        fun playPreset(id: String, x: Double, y: Double, z: Double, scale: Float, duration: Float): Int
        fun playSpec(spec: FxEffectSpec, x: Double, y: Double, z: Double, scale: Float, duration: Float): Int
        fun attachToEntity(entityId: Int, id: String, scale: Float, duration: Float): Int
        fun attachSpecToEntity(entityId: Int, spec: FxEffectSpec, scale: Float, duration: Float): Int
        fun stopHandle(handleId: Int)
        fun detachEntity(entityId: Int)
    }

    @Volatile
    var bridge: RuntimeBridge? = null

    /** Колбэк для открытия полноэкранного редактора VFX на клиенте. */
    @Volatile
    var openStudioCallback: ((String) -> Unit)? = null

    fun play(id: String, x: Double, y: Double, z: Double, scale: Float = 1f, duration: Float = -1f): Int =
        bridge?.playPreset(id, x, y, z, scale, duration) ?: -1

    fun playSpec(spec: FxEffectSpec, x: Double, y: Double, z: Double, scale: Float = 1f, duration: Float = -1f): Int =
        bridge?.playSpec(spec, x, y, z, scale, duration) ?: -1

    /** Привязывает косметическую ауру/эффект к сущности по entityId. Возвращает handleId. */
    fun attachAura(entityId: Int, id: String, scale: Float = 1f, duration: Float = -1f): Int =
        bridge?.attachToEntity(entityId, id, scale, duration) ?: -1

    fun attachCustomAura(entityId: Int, spec: FxEffectSpec, scale: Float = 1f, duration: Float = -1f): Int =
        bridge?.attachSpecToEntity(entityId, spec, scale, duration) ?: -1

    fun stop(handleId: Int) {
        bridge?.stopHandle(handleId)
    }

    fun detachEntity(entityId: Int) {
        bridge?.detachEntity(entityId)
    }

    fun openEditor(presetId: String = "abyss_portal") {
        openStudioCallback?.invoke(presetId)
    }

    fun getPreset(id: String): FxEffectSpec? = FxPresetLibrary.get(id)

    fun listPresets(): List<FxEffectSpec> = FxPresetLibrary.all()

    fun savePreset(spec: FxEffectSpec) = FxPresetLibrary.saveUser(spec)
}