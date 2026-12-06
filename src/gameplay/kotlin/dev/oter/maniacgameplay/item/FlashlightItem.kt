package dev.oter.maniacgameplay.item

import dev.oter.maniacgameplay.ManiacGameplay
import net.minecraft.network.chat.Component
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

class FlashlightItem(properties: Properties) : Item(properties) {
    companion object {
        fun getBattery(stack: ItemStack): Int = stack.get(ManiacGameplay.FLASHLIGHT_BATTERY.get()) ?: 100
        fun setBattery(stack: ItemStack, pct: Int) = stack.set(ManiacGameplay.FLASHLIGHT_BATTERY.get(), pct.coerceIn(0, 100))
        fun isOn(stack: ItemStack): Boolean = stack.get(ManiacGameplay.FLASHLIGHT_ON.get()) == true
        fun setOn(stack: ItemStack, on: Boolean) = stack.set(ManiacGameplay.FLASHLIGHT_ON.get(), on)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        if (!level.isClientSide) {
            val bat = getBattery(stack)
            if (bat <= 0) {
                setOn(stack, false)
                player.displayClientMessage(Component.literal("§cБатарейка разряжена!"), true)
            } else {
                val next = !isOn(stack)
                setOn(stack, next)
                level.playSound(null, player.x, player.y, player.z, ManiacGameplay.SOUND_FLASHLIGHT_CLICK.get(), SoundSource.PLAYERS, 0.8f, 1.0f)
            }
        }
        return InteractionResult.SUCCESS
    }
}

class BatteryItem(properties: Properties) : Item(properties) {
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val batStack = player.getItemInHand(hand)
        if (!level.isClientSide) {
            for (i in 0 until player.inventory.containerSize) {
                val item = player.inventory.getItem(i)
                if (item.`is`(ManiacGameplay.FLASHLIGHT.get()) && FlashlightItem.getBattery(item) < 100) {
                    val next = (FlashlightItem.getBattery(item) + 50).coerceAtMost(100)
                    FlashlightItem.setBattery(item, next)
                    batStack.shrink(1)
                    player.displayClientMessage(Component.literal("§aФонарик заряжен до $next%"), true)
                    return InteractionResult.SUCCESS
                }
            }
            player.displayClientMessage(Component.literal("§7Нет разряженного фонарика в инвентаре"), true)
        }
        return InteractionResult.PASS
    }
}