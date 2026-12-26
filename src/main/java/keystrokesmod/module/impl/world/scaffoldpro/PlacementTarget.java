package keystrokesmod.module.impl.world.scaffoldpro;

import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import org.jetbrains.annotations.NotNull;

/**
 * Immutable placement candidate pairing a solid neighbor block face
 * with the air target position where the new block will be placed.
 */
public final class PlacementTarget {
    private final BlockPos supportPos;
    private final BlockPos targetPos;
    private final EnumFacing facing;
    private final Vec3 hitVec;
    private final double distanceSq;

    public PlacementTarget(@NotNull BlockPos supportPos,
                           @NotNull BlockPos targetPos,
                           @NotNull EnumFacing facing,
                           @NotNull Vec3 hitVec,
                           double distanceSq) {
        this.supportPos = supportPos;
        this.targetPos = targetPos;
        this.facing = facing;
        this.hitVec = hitVec;
        this.distanceSq = distanceSq;
    }

    public @NotNull BlockPos getSupportPos() {
        return supportPos;
    }

    public @NotNull BlockPos getTargetPos() {
        return targetPos;
    }

    public @NotNull EnumFacing getFacing() {
        return facing;
    }

    public @NotNull Vec3 getHitVec() {
        return hitVec;
    }

    public double getDistanceSq() {
        return distanceSq;
    }

    public @NotNull MovingObjectPosition toMovingObjectPosition() {
        return new MovingObjectPosition(hitVec, facing, supportPos);
    }
}
