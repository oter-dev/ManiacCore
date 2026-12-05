package dev.oter.maniacgameplay.item

import dev.oter.maniacgameplay.ManiacGameplay
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.BucketPickup
import net.minecraft.world.phys.HitResult

class CanisterItem(properties: Properties) : Item(properties) {
    companion object {
        const val MAX_FLUID = 1000
        const val BUCKET_AMOUNT = 250

        fun getFluid(stack: ItemStack): Int =
            stack.get(ManiacGameplay.CANISTER_FLUID.get()) ?: 0

        fun setFluid(stack: ItemStack, amount: Int) {
            stack.set(ManiacGameplay.CANISTER_FLUID.get(), amount.coerceIn(0, MAX_FLUID))
        }
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        val current = getFluid(stack)
        if (current >= MAX_FLUID) return InteractionResult.PASS

        val hit = getPlayerPOVHitResult(level, player, ClipContext.Fluid.SOURCE_ONLY)
        if (hit.type != HitResult.Type.BLOCK) return InteractionResult.PASS

        val pos = hit.blockPos
        val fluidState = level.getFluidState(pos)
        if (fluidState.isEmpty || !fluidState.isSource) return InteractionResult.PASS

        if (!level.isClientSide) {
            val blockState = level.getBlockState(pos)
            val block = blockState.block
            if (block is BucketPickup) {
                block.pickupBlock(player, level, pos, blockState)
            } else {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 11)
            }
            setFluid(stack, current + BUCKET_AMOUNT)
            level.playSound(null, pos, SoundEvents.BUCKET_FILL, SoundSource.PLAYERS, 1.0f, 1.0f)
        }
        return InteractionResult.SUCCESS
    }
}