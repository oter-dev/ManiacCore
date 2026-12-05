package dev.oter.maniaccore.customization

object CustomizationState {
    var rotation: Float = 0f
    var slimModel: Boolean = false
    var pose: Pose = Pose.IDLE
    var animationTick: Float = 0f

    enum class Pose(val id: String, val displayName: String) {
        IDLE("idle", "Стояние"),
        WALK("walk", "Ходьба"),
        RUN("run", "Бег"),
        SNEAK("sneak", "Крадущийся"),
        SIT("sit", "Сидение"),
        WAVE("wave", "Приветствие"),
        PUNCH("punch", "Атака"),
        JUMP("jump", "Прыжок"),
        SLEEP("sleep", "Лежание")
    }

    fun nextPose() {
        val values = Pose.values()
        val nextIndex = (pose.ordinal + 1) % values.size
        pose = values[nextIndex]
        animationTick = 0f
    }

    fun prevPose() {
        val values = Pose.values()
        val prevIndex = (pose.ordinal - 1 + values.size) % values.size
        pose = values[prevIndex]
        animationTick = 0f
    }

    fun updatePose(targetPose: Pose) {
        pose = targetPose
        animationTick = 0f
    }
}