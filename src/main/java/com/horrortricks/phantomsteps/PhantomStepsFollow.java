package com.horrortricks.phantomsteps;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * One step too many: someone walks along on the path the player has just taken, one step for each of the player's own.
 * When the player stops, he stops too late. When the player turns around, there is only silence.
 */
final class PhantomStepsFollow {
   /** Length of a player's step: the game plays a step sound every 1/0.6 blocks. */
   static final double STRIDE = 5.0 / 3.0;
   /** He stays this far behind on the path. Three steps from here end where his footprints end. */
   static final double FOLLOW_DISTANCE = 8.0;
   static final double LAST_PRINT_DISTANCE = 3.0;
   static final int MAX_EXTRA_STEPS = 3;
   static final int MIN_HEARD_STEPS = 3;
   static final int MAX_HEARD_STEPS = 40;
   /** No sequence right after joining, even if one has been due since the last session. */
   static final int QUIET_AFTER_JOIN_TICKS = 2400;
   private static final double PRINT_SPACING = STRIDE / 2.0;
   private static final double LAST_PRINT_GAP = 0.65;
   private static final float VOLUME_SCALE = 0.32F;
   private static final int ECHO_TICKS = 2;
   private static final int STANDING_STILL_TICKS = 4;
   private static final int LOST_TICKS = 60;
   private static final int LONG_RETRY_MIN_TICKS = 3600;
   private static final int LONG_RETRY_MAX_TICKS = 7200;
   private static final int SILENCE_AFTERWARDS_TICKS = 1200;
   private static final int GROUND_SEARCH_DOWN = 4;
   private static final Map<UUID, Walk> WALKS = new HashMap<>();

   private PhantomStepsFollow() {
   }

   static void tick(ServerLevel level, ServerPlayer player, long gameTime, boolean autoAllowed) {
      if (!PhantomStepsConfig.ONE_STEP_TOO_MANY.get()) {
         WALKS.remove(player.getUUID());
         return;
      }
      Walk walk = WALKS.computeIfAbsent(player.getUUID(), unused -> new Walk(gameTime));
      boolean allowed = autoAllowed || walk.requestedSteps > 0;
      boolean stepped = walk.track(player, gameTime);
      if (!isOnFoot(player) || walk.following && !allowed || walk.isInterrupted()) {
         breakOff(level, player, walk, gameTime);
         walk.path.clear();
         return;
      }
      if (walk.following) {
         continueFollowing(level, player, walk, gameTime, stepped);
      } else if (stepped && allowed && (walk.requestedSteps > 0 || isDue(level, player, walk, gameTime))) {
         tryStart(level, player, walk, gameTime);
      }
   }

   static boolean isFollowing(UUID id) {
      Walk walk = WALKS.get(id);
      return walk != null && walk.following;
   }

   static void forget(UUID id) {
      WALKS.remove(id);
   }

   static void clear() {
      WALKS.clear();
   }

   /** For the command: the next walk is followed, no matter when the last one was. Does not count as progress. */
   static void request(ServerPlayer player, int steps, long gameTime) {
      WALKS.computeIfAbsent(player.getUUID(), unused -> new Walk(gameTime)).requestedSteps = steps;
   }

   /** One step on the first two days it happens, two on the next two, after that two or three. */
   static int extraSteps(int days, RandomSource random) {
      if (days < 2) {
         return 1;
      }
      if (days < 4) {
         return 2;
      }
      return random.nextInt(3) == 0 ? 2 : MAX_EXTRA_STEPS;
   }

   private static boolean isOnFoot(ServerPlayer player) {
      return player.isAlive()
         && !player.isSpectator()
         && !player.isPassenger()
         && !player.isSleeping()
         && !player.isInWater()
         && !player.isFallFlying()
         && !player.getAbilities().flying;
   }

   private static boolean isDue(ServerLevel level, ServerPlayer player, Walk walk, long gameTime) {
      return PhantomStepsProgress.get(level.getServer()).isDue(player.getUUID(), gameTime, player.getRandom())
         && gameTime - walk.since >= QUIET_AFTER_JOIN_TICKS;
   }

   private static void tryStart(ServerLevel level, ServerPlayer player, Walk walk, long gameTime) {
      Vec3 behind = walk.pointBehind(FOLLOW_DISTANCE);
      if (behind == null
         || horizontalDistance(behind, player.position()) < FOLLOW_DISTANCE * 0.65
         || angleToView(player, behind) < 110.0
         || findStepGround(level, behind) == null
         || PhantomStepsEvents.hasPendingSteps(player.getUUID())) {
         return;
      }
      if (walk.requestedSteps > 0) {
         walk.extraSteps = walk.requestedSteps;
      } else if (PhantomStepsEvents.isQuietMoment(level, player)) {
         walk.extraSteps = extraSteps(PhantomStepsProgress.get(level.getServer()).days(player.getUUID()), player.getRandom());
      } else {
         retryLater(level, player, gameTime, PhantomStepsEvents.SHORT_RETRY_MIN_TICKS, PhantomStepsEvents.SHORT_RETRY_MAX_TICKS);
         return;
      }
      walk.following = true;
      walk.heardSteps = 0;
      walk.extraStepsDone = 0;
      walk.followerAt = walk.travelled - FOLLOW_DISTANCE;
      walk.printedAt = walk.followerAt - PRINT_SPACING;
      walk.nextSoundTime = gameTime + ECHO_TICKS;
   }

   private static void continueFollowing(ServerLevel level, ServerPlayer player, Walk walk, long gameTime, boolean stepped) {
      Vec3 follower = walk.pointAt(walk.followerAt);
      if (follower == null || angleToView(player, follower) < 75.0) {
         finish(level, player, walk, gameTime);
         return;
      }
      if (stepped) {
         if (walk.extraStepsDone > 0) {
            finish(level, player, walk, gameTime);
            return;
         }
         walk.followerAt = walk.travelled - FOLLOW_DISTANCE;
         walk.nextSoundTime = gameTime + ECHO_TICKS;
      }
      if (walk.nextSoundTime >= 0L) {
         if (gameTime >= walk.nextSoundTime) {
            walk.nextSoundTime = -1L;
            walk.heardSteps++;
            // Fades in, so nobody can tell when it began.
            takeStep(level, player, walk, Math.min(1.0F, 0.25F + 0.25F * walk.heardSteps));
            if (walk.heardSteps >= MAX_HEARD_STEPS && walk.requestedSteps == 0) {
               walk.following = false;
               retryLater(level, player, gameTime, LONG_RETRY_MIN_TICKS, LONG_RETRY_MAX_TICKS);
            }
         }
         return;
      }
      boolean standsStill = player.onGround() && gameTime - walk.lastMoveTime >= STANDING_STILL_TICKS;
      if (standsStill && walk.heardSteps >= MIN_HEARD_STEPS && gameTime >= walk.nextExtraStepTime()) {
         walk.extraStepsDone++;
         walk.lastExtraStepTime = gameTime;
         walk.followerAt = walk.travelled - FOLLOW_DISTANCE + STRIDE * walk.extraStepsDone;
         takeStep(level, player, walk, 1.0F);
         if (walk.extraStepsDone >= walk.extraSteps) {
            finish(level, player, walk, gameTime);
         }
      } else if (gameTime - walk.lastStepTime > LOST_TICKS) {
         breakOff(level, player, walk, gameTime);
      }
   }

   /** Counts as happened once the player could have noticed it. The prints then always reach up to three blocks behind the player. */
   private static void finish(ServerLevel level, ServerPlayer player, Walk walk, long gameTime) {
      if (walk.heardSteps < MIN_HEARD_STEPS) {
         breakOff(level, player, walk, gameTime);
         return;
      }
      walk.following = false;
      layLastPrints(level, player, walk);
      if (walk.requestedSteps > 0) {
         walk.requestedSteps = 0;
      } else {
         PhantomStepsProgress.get(level.getServer()).completed(player.getUUID(), gameTime, player.getRandom());
      }
      PhantomStepsEvents.keepSilentUntil(player.getUUID(), gameTime + SILENCE_AFTERWARDS_TICKS);
   }

   private static void breakOff(ServerLevel level, ServerPlayer player, Walk walk, long gameTime) {
      if (walk.following) {
         walk.following = false;
         retryLater(level, player, gameTime, PhantomStepsEvents.SHORT_RETRY_MIN_TICKS, PhantomStepsEvents.SHORT_RETRY_MAX_TICKS);
      }
   }

   private static void retryLater(ServerLevel level, ServerPlayer player, long gameTime, int min, int max) {
      Walk walk = WALKS.get(player.getUUID());
      if (walk == null || walk.requestedSteps == 0) {
         PhantomStepsProgress.get(level.getServer())
            .setNextTime(player.getUUID(), gameTime + PhantomStepsEvents.randomInclusive(player.getRandom(), min, max));
      }
   }

   private static void takeStep(ServerLevel level, ServerPlayer player, Walk walk, float strength) {
      Vec3 point = walk.pointAt(walk.followerAt);
      BlockPos ground = point == null ? null : findStepGround(level, point);
      if (ground != null) {
         SoundType soundType = level.getBlockState(ground).getSoundType(level, ground, null);
         RandomSource random = player.getRandom();
         player.connection.send(
            new ClientboundSoundPacket(
               BuiltInRegistries.SOUND_EVENT.wrapAsHolder(soundType.getStepSound()),
               SoundSource.AMBIENT,
               point.x,
               Math.min(point.y, ground.getY() + 1.0),
               point.z,
               soundType.getVolume() * VOLUME_SCALE * strength * PhantomStepsConfig.VOLUME.get().floatValue(),
               soundType.getPitch() * (0.9F + random.nextFloat() * 0.1F),
               random.nextLong()
            )
         );
      }
      if (PhantomStepsNetworking.canSeeFootprints(player)) {
         List<PhantomStepsFootprint> prints = new ArrayList<>();
         layPrintsUpTo(level, player, walk, Math.min(walk.followerAt, walk.travelled - LAST_PRINT_DISTANCE - LAST_PRINT_GAP), prints);
         PhantomStepsNetworking.sendFootprints(player, prints);
      }
   }

   private static void layLastPrints(ServerLevel level, ServerPlayer player, Walk walk) {
      if (PhantomStepsNetworking.canSeeFootprints(player)) {
         List<PhantomStepsFootprint> prints = new ArrayList<>();
         layPrintsToTheEnd(level, player, walk, prints);
         PhantomStepsNetworking.sendFootprints(player, prints);
      }
   }

   private static void layPrintsUpTo(Level level, ServerPlayer player, Walk walk, double end, List<PhantomStepsFootprint> prints) {
      while (walk.printedAt + PRINT_SPACING <= end + 1.0E-6) {
         walk.printedAt += PRINT_SPACING;
         walk.leftFoot = !walk.leftFoot;
         Vec3 point = walk.pointAt(walk.printedAt);
         if (point != null && horizontalDistance(point, player.position()) >= LAST_PRINT_DISTANCE) {
            addPrint(level, point, walk.headingAt(walk.printedAt), walk.leftFoot, prints);
         }
      }
   }

   /** The last two prints stand side by side, three blocks behind the player and pointing at the player. */
   private static void layPrintsToTheEnd(Level level, ServerPlayer player, Walk walk, List<PhantomStepsFootprint> prints) {
      double end = walk.travelled - LAST_PRINT_DISTANCE;
      Vec3 point = walk.pointAt(end);
      while (point != null && end > walk.printedAt && horizontalDistance(point, player.position()) < LAST_PRINT_DISTANCE) {
         end -= 0.1;
         point = walk.pointAt(end);
      }
      if (point == null || end <= walk.printedAt) {
         return;
      }
      layPrintsUpTo(level, player, walk, end - LAST_PRINT_GAP, prints);
      walk.printedAt = end;
      float yaw = yawTowards(point, player.position());
      addPrint(level, point, yaw, true, prints);
      addPrint(level, point, yaw, false, prints);
   }

   private static void addPrint(Level level, Vec3 point, float yaw, boolean left, List<PhantomStepsFootprint> prints) {
      PhantomStepsFootprint print = PhantomStepsFootprint.find(level, point, yaw, left);
      if (print != null) {
         prints.add(print);
      }
   }

   /** For the command: a finished track straight behind the player, as if someone had just walked up. Returns the number of prints. */
   static int showFootprints(ServerLevel level, ServerPlayer player) {
      if (!PhantomStepsNetworking.canSeeFootprints(player)) {
         return 0;
      }
      Walk walk = new Walk(level.getGameTime());
      double length = FOLLOW_DISTANCE + STRIDE * 3.0;
      for (double behind = length; behind >= 0.0; behind -= 0.25) {
         Vec3 point = player.position().add(PhantomStepsFootprint.offset(player.getYRot(), -behind, 0.0));
         BlockPos ground = PhantomStepsEvents.findGroundPos(level, Mth.floor(point.x), player.getBlockY(), Mth.floor(point.z));
         walk.addPoint(new Vec3(point.x, ground == null ? point.y : ground.getY() + 1.0, point.z), length - behind);
      }
      List<PhantomStepsFootprint> prints = new ArrayList<>();
      layPrintsToTheEnd(level, player, walk, prints);
      PhantomStepsNetworking.sendFootprints(player, prints);
      return prints.size();
   }

   /** The block whose sound a player would make here, looked up like the game does it for carpets and thin snow. */
   @Nullable
   private static BlockPos findStepGround(ServerLevel level, Vec3 point) {
      BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
      int startY = Mth.floor(point.y + 0.3);
      for (int y = startY; y >= startY - GROUND_SEARCH_DOWN; y--) {
         pos.set(Mth.floor(point.x), y, Mth.floor(point.z));
         if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) {
            return null;
         }
         BlockState state = level.getBlockState(pos);
         if (!state.getFluidState().isEmpty()) {
            return null;
         }
         if (state.is(BlockTags.INSIDE_STEP_SOUND_BLOCKS)
            || state.is(BlockTags.COMBINATION_STEP_SOUND_BLOCKS)
            || !state.getCollisionShape(level, pos).isEmpty()) {
            return pos.immutable();
         }
      }
      return null;
   }

   private static double horizontalDistance(Vec3 a, Vec3 b) {
      return Math.hypot(a.x - b.x, a.z - b.z);
   }

   private static float yawTowards(Vec3 from, Vec3 to) {
      return (float) Math.toDegrees(Math.atan2(from.x - to.x, to.z - from.z));
   }

   /** 0 is straight ahead, 180 is exactly behind the player. */
   private static double angleToView(ServerPlayer player, Vec3 point) {
      return Math.abs(Mth.wrapDegrees(yawTowards(player.position(), point) - player.getYRot()));
   }

   /** The path a player has just walked and, while someone follows, how far he has come on it. Positions on it are walked blocks. */
   private static final class Walk {
      private static final double KEEP_LENGTH = FOLLOW_DISTANCE + 6.0;
      private static final double MOVED = 0.03;
      private static final double TELEPORTED = 3.0;
      private static final double POINT_SPACING = 0.2;
      private final long since;
      private final Deque<PathPoint> path = new ArrayDeque<>();
      private Vec3 lastPosition;
      private double travelled;
      private float moveDist;
      private float nextStep = 1.0F;
      private long lastStepTime;
      private long lastMoveTime;
      private int stepInterval = 8;
      private int requestedSteps;
      private boolean following;
      private int extraSteps;
      private int extraStepsDone;
      private long lastExtraStepTime;
      private int heardSteps;
      private long nextSoundTime = -1L;
      private double followerAt;
      private double printedAt;
      private boolean leftFoot;

      private Walk(long since) {
         this.since = since;
      }

      /** True right after a teleport. */
      private boolean isInterrupted() {
         return this.path.isEmpty();
      }

      /**
       * Returns true when the player has just heard a step of his own. Counts along like Entity.move does in the player's game.
       * The counter of the server does not fit, it goes on while sneaking and is not reset in another dimension.
       */
      private boolean track(ServerPlayer player, long gameTime) {
         Vec3 position = player.position();
         double moved = this.lastPosition == null ? 0.0 : horizontalDistance(this.lastPosition, position);
         this.lastPosition = position;
         if (moved > TELEPORTED) {
            this.path.clear();
            return false;
         }
         this.travelled += moved;
         if (moved > MOVED) {
            this.lastMoveTime = gameTime;
         }
         if (this.path.isEmpty() || this.travelled - this.path.getLast().at() >= POINT_SPACING) {
            this.addPoint(position, this.travelled);
            while (this.path.getFirst().at() < this.travelled - KEEP_LENGTH) {
               this.path.removeFirst();
            }
         }
         if (player.isPassenger() || player.getAbilities().flying || player.onGround() && player.isDiscrete()) {
            return false;
         }
         this.moveDist += (float) moved * 0.6F;
         if (this.moveDist <= this.nextStep || !player.onGround() && !player.isInWater()) {
            return false;
         }
         this.nextStep = (int) this.moveDist + 1;
         long interval = gameTime - this.lastStepTime;
         if (interval <= 12L) {
            this.stepInterval = Math.max(4, (int) interval);
         }
         this.lastStepTime = gameTime;
         return true;
      }

      private void addPoint(Vec3 position, double at) {
         this.travelled = at;
         this.path.addLast(new PathPoint(position, at));
      }

      /** The first one comes when the player's next step would have been due, each further one a little more hesitant. */
      private long nextExtraStepTime() {
         return this.extraStepsDone == 0
            ? this.lastStepTime + this.stepInterval + ECHO_TICKS
            : this.lastExtraStepTime + this.stepInterval + 2L * this.extraStepsDone;
      }

      @Nullable
      private Vec3 pointBehind(double distance) {
         return this.pointAt(this.travelled - distance);
      }

      @Nullable
      private Vec3 pointAt(double at) {
         PathPoint before = null;
         for (PathPoint point : this.path) {
            if (point.at() >= at) {
               if (before == null) {
                  return point.at() == at ? point.position() : null;
               }
               return before.position().lerp(point.position(), (at - before.at()) / (point.at() - before.at()));
            }
            before = point;
         }
         return null;
      }

      private float headingAt(double at) {
         Vec3 from = this.pointAt(at - 0.4);
         Vec3 to = this.pointAt(at + 0.4);
         Vec3 here = this.pointAt(at);
         return yawTowards(from == null ? here : from, to == null ? here : to);
      }
   }

   private record PathPoint(Vec3 position, double at) {
   }
}
