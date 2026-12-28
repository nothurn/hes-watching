package com.horrortricks.phantomsteps;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One print of a bare foot lying flat on the ground. The direction has 16 steps, like signs.
 * Server and client share the same rules for which ground can carry a print.
 */
public record PhantomStepsFootprint(double x, double y, double z, byte direction, boolean left) {
   public static final TagKey<Block> GROUND = TagKey.create(
      Registries.BLOCK, ResourceLocation.fromNamespaceAndPath(PhantomStepsMod.MOD_ID, "shows_footprints")
   );
   /** Half the size of the drawn foot in blocks: 10 x 6 pixels of a block texture. */
   static final double HALF_LENGTH = 5.0 / 16.0;
   static final double HALF_WIDTH = 3.0 / 16.0;
   /** Each foot is set down this far beside the path. */
   private static final double SIDE_OFFSET = 0.2;
   private static final int SEARCH_DOWN = 4;

   public static final StreamCodec<ByteBuf, PhantomStepsFootprint> STREAM_CODEC = StreamCodec.composite(
      ByteBufCodecs.DOUBLE,
      PhantomStepsFootprint::x,
      ByteBufCodecs.DOUBLE,
      PhantomStepsFootprint::y,
      ByteBufCodecs.DOUBLE,
      PhantomStepsFootprint::z,
      ByteBufCodecs.BYTE,
      PhantomStepsFootprint::direction,
      ByteBufCodecs.BOOL,
      PhantomStepsFootprint::left,
      PhantomStepsFootprint::new
   );

   /**
    * The print of one foot beside a point on the path. On the edge of a block both feet move inwards until they fit.
    * Returns null if a print would not show there.
    */
   @Nullable
   static PhantomStepsFootprint find(Level level, Vec3 path, float yaw, boolean left) {
      byte direction = (byte) (Mth.floor(yaw / 22.5F + 0.5F) & 15);
      PhantomStepsFootprint print = beside(level, path, direction, left);
      if (print != null && beside(level, path, direction, !left) != null) {
         return print;
      }
      double sin = Math.abs(Math.sin(Math.toRadians(direction * 22.5)));
      double cos = Math.abs(Math.cos(Math.toRadians(direction * 22.5)));
      double marginX = cos * (SIDE_OFFSET + HALF_WIDTH) + sin * HALF_LENGTH;
      double marginZ = sin * (SIDE_OFFSET + HALF_WIDTH) + cos * HALF_LENGTH;
      Vec3 inside = new Vec3(
         Mth.clamp(path.x, Mth.floor(path.x) + marginX, Mth.floor(path.x) + 1.0 - marginX),
         path.y,
         Mth.clamp(path.z, Mth.floor(path.z) + marginZ, Mth.floor(path.z) + 1.0 - marginZ)
      );
      PhantomStepsFootprint moved = beside(level, inside, direction, left);
      return moved != null ? moved : print;
   }

   @Nullable
   private static PhantomStepsFootprint beside(Level level, Vec3 path, byte direction, boolean left) {
      Vec3 point = path.add(offset(direction * 22.5F, 0.0, left ? -SIDE_OFFSET : SIDE_OFFSET));
      Double top = groundTop(level, point.x, path.y, point.z);
      if (top == null) {
         return null;
      }
      PhantomStepsFootprint print = new PhantomStepsFootprint(point.x, top, point.z, direction, left);
      return print.liesOnGround(level) ? print : null;
   }

   /** False as soon as the ground is dug away, covered or no longer snow, sand or mud. Never loads a chunk. */
   boolean liesOnGround(Level level) {
      for (int corner = 0; corner < 4; corner++) {
         Vec3 point = this.corner(corner, HALF_LENGTH, HALF_WIDTH);
         Double top = groundTop(level, point.x, this.y, point.z);
         if (top == null || Math.abs(top - this.y) > 0.01) {
            return false;
         }
      }
      return true;
   }

   boolean isGroundLoaded(Level level) {
      for (int corner = 0; corner < 4; corner++) {
         if (!level.isLoaded(BlockPos.containing(this.corner(corner, HALF_LENGTH, HALF_WIDTH)))) {
            return false;
         }
      }
      return true;
   }

   /** The block the print lies on. */
   public BlockPos ground() {
      return BlockPos.containing(this.x, this.y - 0.01, this.z);
   }

   /** Corners counted against the clock as seen from above: front left, back left, back right, front right. The toes point to the front. */
   public Vec3 corner(int index, double halfLength, double halfWidth) {
      double forward = index == 0 || index == 3 ? halfLength : -halfLength;
      double right = index >= 2 ? halfWidth : -halfWidth;
      return new Vec3(this.x, this.y, this.z).add(offset(this.direction * 22.5F, forward, right));
   }

   static Vec3 offset(float yaw, double forward, double right) {
      double radians = Math.toRadians(yaw);
      double sin = Math.sin(radians);
      double cos = Math.cos(radians);
      return new Vec3(-sin * forward - cos * right, 0.0, cos * forward - sin * right);
   }

   @Nullable
   private static Double groundTop(Level level, double x, double feetY, double z) {
      BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
      int startY = Mth.floor(feetY + 0.3);
      for (int y = startY; y >= startY - SEARCH_DOWN; y--) {
         pos.set(Mth.floor(x), y, Mth.floor(z));
         if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) {
            return null;
         }
         BlockState state = level.getBlockState(pos);
         if (!state.isAir()) {
            return state.is(GROUND) && state.getFluidState().isEmpty() ? y + state.getShape(level, pos).max(Direction.Axis.Y) : null;
         }
      }
      return null;
   }
}
