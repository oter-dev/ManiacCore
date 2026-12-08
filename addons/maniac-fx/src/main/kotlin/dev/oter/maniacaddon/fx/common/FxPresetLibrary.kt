package dev.oter.maniacaddon.fx.common

import java.util.LinkedHashMap

/**
 * Единый реестр встроенных и пользовательских пресетов (общий для редактора, мира и косметики).
 */
object FxPresetLibrary {
    private val builtIns = LinkedHashMap<String, FxEffectSpec>()
    private val userPresets = LinkedHashMap<String, FxEffectSpec>()

    init {
        registerBuiltIns()
        reloadUserPresets()
    }

    fun reloadUserPresets() {
        userPresets.clear()
        for (spec in FxStorage.loadAllUserPresets()) {
            userPresets[spec.id] = spec
        }
    }

    fun get(id: String): FxEffectSpec? = userPresets[id] ?: builtIns[id]

    fun all(): List<FxEffectSpec> {
        val merged = LinkedHashMap<String, FxEffectSpec>()
        merged.putAll(builtIns)
        merged.putAll(userPresets)
        return merged.values.toList()
    }

    fun saveUser(spec: FxEffectSpec) {
        val clean = spec.copy(builtIn = false)
        userPresets[clean.id] = clean
        FxStorage.saveUserPreset(clean)
    }

    fun deleteUser(id: String): Boolean {
        userPresets.remove(id)
        return FxStorage.deleteUserPreset(id)
    }

    fun createBlank(id: String, name: String): FxEffectSpec = FxEffectSpec(
        id = id,
        name = name,
        description = "Пользовательский эффект",
        builtIn = false,
        nodes = listOf(
            FxNodeSpec(
                id = "motes_1",
                name = "Частицы",
                kind = FxNodeKind.EMITTER,
                position = FxVec3(0f, 0.2f, 0f),
                emitter = FxEmitterConfig()
            )
        ),
        timeline = FxTimeline(duration = 4.0f, loop = true)
    )

    private fun registerBuiltIns() {
        val defaults = listOf(
            // 1. Портал Бездны со скриншота
            FxEffectSpec(
                id = "abyss_portal",
                name = "Портал Бездны",
                description = "Магический круг с пентаграммой, рунами и тёмно-фиолетовым вихрем",
                builtIn = true,
                boundingRadius = 4.5f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "vortex_core",
                        name = "Ядро Бездны",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.014f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_VORTEX,
                            blend = FxBlendMode.ALPHA,
                            radius = 1.52f,
                            spinSpeedDeg = -14f,
                            pulseAmp = 0.03f,
                            color = FxRgba(0.14f, 0.05f, 0.26f, 0.96f)
                        )
                    ),
                    FxNodeSpec(
                        id = "vortex_glow",
                        name = "Фиолетовый вихрь",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.020f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_VORTEX,
                            blend = FxBlendMode.ADDITIVE,
                            radius = 1.62f,
                            spinSpeedDeg = 28f,
                            pulseAmp = 0.06f,
                            color = FxRgba(0.62f, 0.32f, 1.0f, 0.85f)
                        )
                    ),
                    FxNodeSpec(
                        id = "pentagram_ring",
                        name = "Круг с пентаграммой",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.028f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_CIRCLE,
                            blend = FxBlendMode.ADDITIVE,
                            radius = 2.55f,
                            spinSpeedDeg = 16f,
                            pulseAmp = 0.04f,
                            color = FxRgba(1f, 1f, 1f, 0.98f)
                        )
                    ),
                    FxNodeSpec(
                        id = "void_wisps",
                        name = "Искры Бездны",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 0.08f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SOFT_GLOW,
                            shape = FxSpawnShape.RING,
                            radius = 1.5f,
                            rate = 26f,
                            lifetimeMin = 1.0f,
                            lifetimeMax = 1.9f,
                            speedMin = 0.4f,
                            speedMax = 1.1f,
                            gravity = -0.25f,
                            drag = 0.45f,
                            noiseStrength = 0.45f,
                            sizeStart = 0.13f,
                            sizeEnd = 0.03f,
                            colorStart = FxRgba(0.92f, 0.78f, 1f, 0.95f),
                            colorEnd = FxRgba(0.35f, 0.15f, 0.9f, 0f),
                            trailWidth = 0.03f,
                            trailLifetime = 0.25f
                        )
                    )
                ),
                timeline = FxTimeline(
                    duration = 8.0f,
                    loop = true,
                    tracks = listOf(
                        FxTrack("pentagram_ring", FxAnimProperty.SCALE, listOf(
                            FxKeyframe(0.0f, 0.1f, FxInterp.EASE_IN_OUT),
                            FxKeyframe(0.45f, 1.0f, FxInterp.LINEAR),
                            FxKeyframe(7.3f, 1.0f, FxInterp.EASE_IN_OUT),
                            FxKeyframe(8.0f, 0.0f, FxInterp.LINEAR)
                        ))
                    )
                )
            ),
            // 2. Аркановый щит
            FxEffectSpec(
                id = "arcane_ward",
                name = "Магический щит",
                description = "Силовой купол с руническим кругом, орбитой и дугами",
                builtIn = true,
                boundingRadius = 4.0f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "ward_circle",
                        name = "Круг щита",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.02f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_CIRCLE,
                            radius = 2.1f,
                            spinSpeedDeg = 32f,
                            color = FxRgba(0.35f, 0.78f, 1f, 0.88f)
                        )
                    ),
                    FxNodeSpec(
                        id = "ward_dome",
                        name = "Купол Френеля",
                        kind = FxNodeKind.SPHERE_DOME,
                        position = FxVec3(0f, 0.85f, 0f),
                        dome = FxDomeConfig(radius = 1.45f, color = FxRgba(0.35f, 0.75f, 1f, 0.34f))
                    ),
                    FxNodeSpec(
                        id = "ward_motes",
                        name = "Рунические огни",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 0.1f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.RUNE_GLYPH,
                            shape = FxSpawnShape.DISC,
                            radius = 1.35f,
                            rate = 20f,
                            lifetimeMin = 1.3f,
                            lifetimeMax = 2.1f,
                            gravity = -0.25f,
                            sizeStart = 0.16f,
                            sizeEnd = 0.05f,
                            colorStart = FxRgba(0.45f, 0.85f, 1f, 0.9f),
                            colorEnd = FxRgba(0.2f, 0.55f, 1f, 0f),
                            trailWidth = 0.04f
                        )
                    )
                ),
                timeline = FxTimeline(duration = 6.0f, loop = true)
            ),
            // 3. Небесный удар
            FxEffectSpec(
                id = "sky_judgment",
                name = "Небесный луч",
                description = "Мощный золотой столб света с ударной вспышкой и тряской",
                builtIn = true,
                boundingRadius = 10f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "pillar_outer",
                        name = "Столб света",
                        kind = FxNodeKind.BEAM,
                        beam = FxBeamConfig(
                            endOffset = FxVec3(0f, 120f, 0f),
                            width = 2.2f,
                            segments = 24,
                            noiseAmp = 0.3f,
                            color = FxRgba(1f, 0.78f, 0.35f, 0.85f),
                            taperEnd = true
                        )
                    ),
                    FxNodeSpec(
                        id = "pillar_core",
                        name = "Ядро луча",
                        kind = FxNodeKind.BEAM,
                        beam = FxBeamConfig(
                            endOffset = FxVec3(0f, 120f, 0f),
                            width = 0.7f,
                            segments = 4,
                            noiseAmp = 0f,
                            color = FxRgba(1f, 0.96f, 0.86f, 0.95f),
                            taperEnd = true
                        )
                    ),
                    FxNodeSpec(
                        id = "sky_sparks",
                        name = "Ударные искры",
                        kind = FxNodeKind.EMITTER,
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SPARK_STREAK,
                            shape = FxSpawnShape.RING,
                            radius = 0.4f,
                            rate = 0f,
                            burst = 44,
                            speedMin = 3f,
                            speedMax = 9f,
                            gravity = 8.5f,
                            sizeStart = 0.09f,
                            sizeEnd = 0.02f,
                            colorStart = FxRgba.GOLD,
                            colorEnd = FxRgba(1f, 0.4f, 0.1f, 0f),
                            velocityAligned = true,
                            collideWithWorld = true
                        )
                    ),
                    FxNodeSpec(
                        id = "sky_shake",
                        name = "Тряска удара",
                        kind = FxNodeKind.CAMERA_SHAKE,
                        shake = FxShakeConfig(strength = 1.5f, maxDistance = 48f)
                    )
                ),
                timeline = FxTimeline(
                    duration = 4.5f,
                    loop = false,
                    tracks = listOf(
                        FxTrack("pillar_outer", FxAnimProperty.SCALE, listOf(
                            FxKeyframe(0.0f, 0.0f, FxInterp.EASE_IN_OUT),
                            FxKeyframe(0.15f, 1.0f, FxInterp.LINEAR),
                            FxKeyframe(1.4f, 1.0f, FxInterp.EASE_IN_OUT),
                            FxKeyframe(2.8f, 0.0f, FxInterp.LINEAR)
                        ))
                    )
                )
            ),
            // 4. Грозовая кара
            FxEffectSpec(
                id = "storm_smite",
                name = "Удар молнии",
                description = "Молния из грозового облака с отскакивающими искрами",
                builtIn = true,
                boundingRadius = 5f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "bolt_main",
                        name = "Разряд молнии",
                        kind = FxNodeKind.BEAM,
                        position = FxVec3(0f, 4.0f, 0f),
                        beam = FxBeamConfig(
                            endOffset = FxVec3(0f, -4.0f, 0f),
                            width = 0.18f,
                            segments = 22,
                            noiseAmp = 0.45f,
                            noiseFreq = 2.8f,
                            noiseSpeed = 16f,
                            color = FxRgba(0.78f, 0.90f, 1.0f, 1.0f)
                        )
                    ),
                    FxNodeSpec(
                        id = "storm_cloud",
                        name = "Грозовое облако",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 3.8f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SMOKE_PUFF,
                            blend = FxBlendMode.ALPHA,
                            shape = FxSpawnShape.SPHERE,
                            radius = 0.8f,
                            rate = 8f,
                            burst = 6,
                            speedMin = 0.1f,
                            speedMax = 0.3f,
                            gravity = 0f,
                            sizeStart = 1.1f,
                            sizeEnd = 1.6f,
                            colorStart = FxRgba(0.16f, 0.17f, 0.22f, 0.65f),
                            colorEnd = FxRgba(0.16f, 0.17f, 0.22f, 0f)
                        )
                    ),
                    FxNodeSpec(
                        id = "bolt_sparks",
                        name = "Искры разряда",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 0.1f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SPARK_STREAK,
                            rate = 0f,
                            burst = 34,
                            speedMin = 2.5f,
                            speedMax = 6.5f,
                            gravity = 8.5f,
                            sizeStart = 0.08f,
                            sizeEnd = 0.02f,
                            colorStart = FxRgba.CYAN,
                            colorEnd = FxRgba(0.4f, 0.7f, 1f, 0f),
                            velocityAligned = true,
                            collideWithWorld = true,
                            trailWidth = 0.03f
                        )
                    )
                ),
                timeline = FxTimeline(duration = 2.0f, loop = false)
            ),
            // 5. Тепловой взрыв
            FxEffectSpec(
                id = "thermal_blast",
                name = "Взрыв + Ударная волна",
                description = "Огненное ядро, дым, искры с рикошетом и волна по земле",
                builtIn = true,
                boundingRadius = 6f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "blast_fire",
                        name = "Пламя",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 0.4f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SMOKE_PUFF,
                            rate = 0f,
                            burst = 45,
                            lifetimeMin = 0.4f,
                            lifetimeMax = 0.8f,
                            speedMin = 1.5f,
                            speedMax = 4.5f,
                            gravity = -0.8f,
                            drag = 2.4f,
                            sizeStart = 0.45f,
                            sizeEnd = 1.25f,
                            colorStart = FxRgba(1f, 0.9f, 0.55f, 1f),
                            colorEnd = FxRgba(0.4f, 0.06f, 0.02f, 0f)
                        )
                    ),
                    FxNodeSpec(
                        id = "blast_wave",
                        name = "Ударная волна",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.04f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_CIRCLE,
                            radius = 4.2f,
                            spinSpeedDeg = 20f,
                            color = FxRgba(1f, 0.82f, 0.48f, 0.85f)
                        )
                    ),
                    FxNodeSpec(
                        id = "blast_flash",
                        name = "Вспышка",
                        kind = FxNodeKind.SCREEN_FLASH,
                        flash = FxFlashConfig(color = FxRgba(1f, 0.78f, 0.4f, 0.28f))
                    )
                ),
                timeline = FxTimeline(
                    duration = 2.6f,
                    loop = false,
                    tracks = listOf(
                        FxTrack("blast_wave", FxAnimProperty.SCALE, listOf(
                            FxKeyframe(0.0f, 0.1f, FxInterp.LINEAR),
                            FxKeyframe(0.55f, 1.3f, FxInterp.EASE_IN_OUT)
                        )),
                        FxTrack("blast_wave", FxAnimProperty.ALPHA, listOf(
                            FxKeyframe(0.0f, 0.9f, FxInterp.LINEAR),
                            FxKeyframe(0.55f, 0.0f, FxInterp.LINEAR)
                        ))
                    )
                )
            ),
            // 6. Поток душ
            FxEffectSpec(
                id = "soul_harvest",
                name = "Вихрь душ",
                description = "Поднимающиеся бирюзовые души со шлейфами",
                builtIn = true,
                boundingRadius = 3.5f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "souls",
                        name = "Огоньки душ",
                        kind = FxNodeKind.EMITTER,
                        position = FxVec3(0f, 0.2f, 0f),
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SOFT_GLOW,
                            shape = FxSpawnShape.RING,
                            radius = 0.65f,
                            rate = 32f,
                            lifetimeMin = 1.1f,
                            lifetimeMax = 1.9f,
                            speedMin = 0.5f,
                            speedMax = 1.1f,
                            gravity = -0.35f,
                            noiseStrength = 0.45f,
                            sizeStart = 0.11f,
                            sizeEnd = 0.03f,
                            colorStart = FxRgba(0.6f, 0.92f, 1f, 0.95f),
                            colorEnd = FxRgba(0.25f, 0.5f, 0.95f, 0f),
                            trailWidth = 0.04f,
                            trailLifetime = 0.35f
                        )
                    )
                ),
                timeline = FxTimeline(duration = 4.0f, loop = true)
            ),
            // 7. Аура маньяка
            FxEffectSpec(
                id = "maniac_bloodlust",
                name = "Жажда крови (Маньяк)",
                description = "Пульсирующий багровый круг и тлеющие угли для роли Маньяка",
                builtIn = true,
                boundingRadius = 3.0f,
                nodes = listOf(
                    FxNodeSpec(
                        id = "blood_ring",
                        name = "Кровавая печать",
                        kind = FxNodeKind.GROUND_CIRCLE,
                        position = FxVec3(0f, 0.025f, 0f),
                        circle = FxCircleConfig(
                            sprite = FxSpriteKind.ABYSS_CIRCLE,
                            radius = 1.35f,
                            spinSpeedDeg = -34f,
                            pulseAmp = 0.12f,
                            pulseFreq = 7.5f,
                            color = FxRgba.CRIMSON
                        )
                    ),
                    FxNodeSpec(
                        id = "blood_embers",
                        name = "Алые искры",
                        kind = FxNodeKind.EMITTER,
                        emitter = FxEmitterConfig(
                            sprite = FxSpriteKind.SOFT_GLOW,
                            shape = FxSpawnShape.RING,
                            radius = 0.85f,
                            rate = 26f,
                            gravity = -0.3f,
                            noiseStrength = 0.5f,
                            sizeStart = 0.11f,
                            sizeEnd = 0.03f,
                            colorStart = FxRgba(1f, 0.2f, 0.25f, 0.95f),
                            colorEnd = FxRgba(0.4f, 0.02f, 0.05f, 0f)
                        )
                    )
                ),
                timeline = FxTimeline(duration = 3.5f, loop = true)
            )
        )

        for (spec in defaults) {
            builtIns[spec.id] = spec
        }
    }
}