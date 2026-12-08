package dev.oter.maniacaddon.fx.vfx

import com.mojang.blaze3d.vertex.BufferBuilder
import dev.oter.maniacaddon.fx.opt.AdaptiveFpsGovernor
import dev.oter.maniacaddon.fx.opt.ShaderCompat
import dev.oter.maniacaddon.fx.render.*
import org.joml.Matrix4f
import kotlin.math.*
import kotlin.random.Random

/**
 * Все эффекты переработаны без JSON-интерпретации и строковых выражений.
 * Дополнительно добавлен ABYSS_PORTAL (по скриншоту) и игровые эффекты ManiacCore.
 */
enum class FxPreset(
    val id: String,
    val defaultDuration: Float,
    val boundingRadius: Float,
    val description: String
) {
    ABYSS_PORTAL(
        id = "abyss_portal",
        defaultDuration = 10.0f,
        boundingRadius = 4.5f,
        description = "Магический круг бездны с пентаграммой, рунами и тёмно-фиолетовым вихрем"
    ),
    ARCANE_WARD(
        id = "arcane_ward",
        defaultDuration = 6.0f,
        boundingRadius = 4.0f,
        description = "Магический щит с орбитальными рунами, шлейфами, дугами и куполом Френеля"
    ),
    SKY_JUDGMENT(
        id = "sky_judgment",
        defaultDuration = 5.5f,
        boundingRadius = 12.0f,
        description = "Небесный золотой луч с ударной вспышкой, кольцом и тряской камеры"
    ),
    STORM_SMITE(
        id = "storm_smite",
        defaultDuration = 2.0f,
        boundingRadius = 6.0f,
        description = "Удар молнии из грозовой тучи с отскакивающими искрами"
    ),
    THERMAL_BLAST(
        id = "thermal_blast",
        defaultDuration = 3.0f,
        boundingRadius = 7.0f,
        description = "Взрыв с огненным ядром, ударной волной, дымом и искрами"
    ),
    CELEBRATION_SALVO(
        id = "celebration_salvo",
        defaultDuration = 5.0f,
        boundingRadius = 14.0f,
        description = "Залп радужных фейерверков со шлейфами и вторичным салютом"
    ),
    SOUL_HARVEST(
        id = "soul_harvest",
        defaultDuration = 4.0f,
        boundingRadius = 3.5f,
        description = "Спираль душ со светящимися шлейфами и виньеткой"
    ),
    MANIAC_BLOODLUST(
        id = "maniac_bloodlust",
        defaultDuration = 3.5f,
        boundingRadius = 3.0f,
        description = "Кровавая аура маньяка с пульсом и тлеющими искрами"
    ),
    GENERATOR_SURGE(
        id = "generator_surge",
        defaultDuration = 2.2f,
        boundingRadius = 3.5f,
        description = "Электрический выброс и искры (для объектов/генераторов ManiacCore)"
    );

    companion object {
        fun find(id: String): FxPreset? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }
    }
}