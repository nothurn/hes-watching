package com.horrortricks.phantomsteps;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerRespawnEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent.Post;

@EventBusSubscriber(modid = "phantomsteps")
public final class PhantomStepsEvents {
   public static final float STEP_VOLUME_SCALE = 0.55F;
   private static final int COMMAND_PERMISSION_LEVEL = 2;
   private static final int SEARCH_ABOVE = 2;
   private static final int SEARCH_BELOW = 8;
   private static final int MIN_STEPS_PER_SEQUENCE = 2;
   private static final int MAX_STEPS_PER_SEQUENCE = 3;
   private static final int MAX_CANDIDATE_ATTEMPTS = 12;
   private static final double STEP_DISTANCE = 1.667;
   private static final int BASE_STEP_INTERVAL_TICKS = 8;
   private static final int STEP_INTERVAL_JITTER_TICKS = 1;
   public static final int SHORT_RETRY_MIN_TICKS = 600;
   public static final int SHORT_RETRY_MAX_TICKS = 1200;
   public static final int LEVEL_SPACING_MIN_TICKS = 600;
   public static final int LEVEL_SPACING_MAX_TICKS = 1200;
   private static final int COMBAT_QUIET_TICKS = 200;
   private static final double WARDEN_SUPPRESSION_RADIUS = 48.0;
   private static final Map<UUID, Long> NEXT_SEQUENCE_GAME_TIME = new HashMap<>();
   private static final Map<UUID, Deque<PendingStep>> PENDING_STEPS = new HashMap<>();
   private static final Map<UUID, SequenceContext> ACTIVE_SEQUENCE_CONTEXT = new HashMap<>();
   private static final Map<ServerLevel, Long> NEXT_LEVEL_SEQUENCE_GAME_TIME = new WeakHashMap<>();

   private PhantomStepsEvents() {
   }

   @SubscribeEvent
   public static void onLevelTick(Post event) {
      if (!(event.getLevel() instanceof ServerLevel level)) {
         return;
      }

      if (!PhantomStepsConfig.ENABLED.get()) {
         PENDING_STEPS.clear();
         ACTIVE_SEQUENCE_CONTEXT.clear();
         PhantomStepsFollow.clear();
         return;
      }

      long gameTime = level.getGameTime();
      boolean autoAllowed = PhantomStepsHauntedBridge.isAutoTriggerAllowed();
      for (ServerPlayer player : level.players()) {
         processPendingSteps(level, player, gameTime);
         PhantomStepsFollow.tick(level, player, gameTime, autoAllowed);
         if (autoAllowed && !PhantomStepsFollow.isFollowing(player.getUUID())) {
            processSequenceTimer(level, player, gameTime);
         }
      }
   }

   @SubscribeEvent
   public static void onPlayerLoggedOut(PlayerLoggedOutEvent event) {
      UUID id = event.getEntity().getUUID();
      NEXT_SEQUENCE_GAME_TIME.remove(id);
      PENDING_STEPS.remove(id);
      ACTIVE_SEQUENCE_CONTEXT.remove(id);
      PhantomStepsFollow.forget(id);
   }

   @SubscribeEvent
   public static void onPlayerChangedDimension(PlayerChangedDimensionEvent event) {
      UUID id = event.getEntity().getUUID();
      PENDING_STEPS.remove(id);
      ACTIVE_SEQUENCE_CONTEXT.remove(id);
      PhantomStepsFollow.forget(id);
   }

   @SubscribeEvent
   public static void onPlayerRespawn(PlayerRespawnEvent event) {
      PhantomStepsFollow.forget(event.getEntity().getUUID());
   }

   @SubscribeEvent
   public static void onServerStopped(ServerStoppedEvent event) {
      NEXT_SEQUENCE_GAME_TIME.clear();
      PENDING_STEPS.clear();
      ACTIVE_SEQUENCE_CONTEXT.clear();
      NEXT_LEVEL_SEQUENCE_GAME_TIME.clear();
      PhantomStepsFollow.clear();
   }

   @SubscribeEvent
   public static void onRegisterCommands(RegisterCommandsEvent event) {
      register(event.getDispatcher());
   }

   private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
      dispatcher.register(
         Commands.literal("phantomsteps")
            .requires(source -> source.hasPermission(COMMAND_PERMISSION_LEVEL))
            .then(
               Commands.literal("trigger")
                  .executes(ctx -> triggerCommand(ctx.getSource(), null, WalkMode.AUTO))
                  .then(
                     Commands.literal("approach")
                        .executes(ctx -> triggerCommand(ctx.getSource(), null, WalkMode.APPROACH))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerCommand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), WalkMode.APPROACH))
                        )
                  )
                  .then(
                     Commands.literal("upstairs")
                        .executes(ctx -> triggerCommand(ctx.getSource(), null, WalkMode.UPSTAIRS))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> triggerCommand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), WalkMode.UPSTAIRS))
                        )
                  )
                  .then(
                     Commands.literal("extra_step")
                        .executes(ctx -> extraStepCommand(ctx.getSource(), null, 0))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> extraStepCommand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), 0))
                              .then(
                                 Commands.argument("steps", IntegerArgumentType.integer(1, PhantomStepsFollow.MAX_EXTRA_STEPS))
                                    .executes(
                                       ctx -> extraStepCommand(
                                          ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), IntegerArgumentType.getInteger(ctx, "steps")
                                       )
                                    )
                              )
                        )
                  )
                  .then(
                     Commands.literal("footprints")
                        .executes(ctx -> footprintsCommand(ctx.getSource(), null))
                        .then(
                           Commands.argument("targets", EntityArgument.players())
                              .executes(ctx -> footprintsCommand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets")))
                        )
                  )
                  .then(
                     Commands.argument("targets", EntityArgument.players())
                        .executes(ctx -> triggerCommand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), WalkMode.AUTO))
                  )
            )
      );
   }

   private static int triggerCommand(CommandSourceStack source, Collection<ServerPlayer> explicitTargets, WalkMode mode) {
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      if (targets.isEmpty()) {
         source.sendFailure(Component.literal("No target players found for phantom footsteps."));
         return 0;
      }

      int started = 0;
      for (ServerPlayer player : targets) {
         ServerLevel level = player.serverLevel();
         if (startPhantomWalk(level, player, level.getGameTime(), 3, mode)) {
            started++;
         }
      }

      if (started == 0) {
         source.sendFailure(Component.literal("No suitable solid surface nearby for phantom footsteps (" + mode.name().toLowerCase() + ")."));
         return 0;
      }

      int finalStarted = started;
      source.sendSuccess(
         () -> Component.literal("Started phantom footstep sequence (" + mode.name().toLowerCase() + ") for " + finalStarted + " player(s)."),
         true
      );
      return started;
   }

   /** Steps 0 means: as many as the player has come to by now. */
   private static int extraStepCommand(CommandSourceStack source, Collection<ServerPlayer> explicitTargets, int steps) {
      if (!PhantomStepsConfig.ENABLED.get() || !PhantomStepsConfig.ONE_STEP_TOO_MANY.get()) {
         source.sendFailure(message("switched_off", "This is switched off in the config: %s", "oneStepTooMany"));
         return 0;
      }
      Collection<ServerPlayer> targets = resolveTargets(source, explicitTargets);
      for (ServerPlayer player : targets) {
         int wanted = steps > 0
            ? steps
            : PhantomStepsFollow.extraSteps(PhantomStepsProgress.get(source.getServer()).days(player.getUUID()), player.getRandom());
         PhantomStepsFollow.request(player, wanted, player.serverLevel().getGameTime());
      }
      int count = targets.size();
      source.sendSuccess(
         () -> message("extra_step", "Players who will be followed: %s. Walk straight on for about 15 blocks, then stop.", count), true
      );
      return count;
   }

   private static int footprintsCommand(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      if (!PhantomStepsConfig.ENABLED.get() || !PhantomStepsConfig.FOOTPRINTS.get()) {
         source.sendFailure(message("switched_off", "This is switched off in the config: %s", "footprints"));
         return 0;
      }
      int prints = 0;
      for (ServerPlayer player : resolveTargets(source, explicitTargets)) {
         prints += PhantomStepsFollow.showFootprints(player.serverLevel(), player);
      }
      if (prints == 0) {
         source.sendFailure(message("no_footprints", "No footprints. There has to be snow, sand or mud behind the player, and the player needs the mod."));
         return 0;
      }
      int count = prints;
      source.sendSuccess(() -> message("footprints", "Footprints behind the player: %s", count), true);
      return prints;
   }

   private static Component message(String key, String english, Object... args) {
      return Component.translatableWithFallback("commands.phantomsteps." + key, english, args);
   }

   private static Collection<ServerPlayer> resolveTargets(CommandSourceStack source, Collection<ServerPlayer> explicitTargets) {
      if (explicitTargets != null) {
         return explicitTargets;
      }
      ServerPlayer executor = tryGetExecutor(source);
      return executor != null ? List.of(executor) : source.getServer().getPlayerList().getPlayers();
   }

   private static ServerPlayer tryGetExecutor(CommandSourceStack source) {
      try {
         return source.getPlayerOrException();
      } catch (CommandSyntaxException e) {
         return null;
      }
   }

   private static void processSequenceTimer(ServerLevel level, ServerPlayer player, long gameTime) {
      UUID id = player.getUUID();
      Long next = NEXT_SEQUENCE_GAME_TIME.get(id);
      if (next == null) {
         scheduleNextSequence(id, gameTime, player.getRandom());
      } else if (gameTime >= next) {
         Long sharedNext = NEXT_LEVEL_SEQUENCE_GAME_TIME.get(level);
         if (sharedNext != null && gameTime < sharedNext) {
            NEXT_SEQUENCE_GAME_TIME.put(id, sharedNext);
            return;
         }
         if (isQuietMoment(level, player)) {
            boolean started = startPhantomWalk(level, player, gameTime, -1);
            if (started) {
               scheduleNextSequence(id, gameTime, player.getRandom());
               scheduleNextLevelSpacing(level, gameTime, player.getRandom());
            } else {
               // OneBlock void safety: NEVER burn the long interval when no walkable ground was found!
               scheduleShortRetry(id, gameTime, player.getRandom());
            }
         } else {
            scheduleShortRetry(id, gameTime, player.getRandom());
         }
      }
   }

   public static void scheduleNextSequence(UUID id, long gameTime, RandomSource random) {
      int delay = randomSequenceDelay(random);
      if (delay != Integer.MAX_VALUE) {
         NEXT_SEQUENCE_GAME_TIME.put(id, gameTime + delay);
      }
   }

   private static void scheduleNextLevelSpacing(ServerLevel level, long gameTime, RandomSource random) {
      // Short 30..60 s anti-spam spacing between different players instead of 24-min MP lockout!
      NEXT_LEVEL_SEQUENCE_GAME_TIME.put(level, gameTime + randomInclusive(random, LEVEL_SPACING_MIN_TICKS, LEVEL_SPACING_MAX_TICKS));
   }

   public static int randomSequenceDelay(RandomSource random) {
      int min = PhantomStepsHauntedBridge.scaleIntervalTicks(PhantomStepsConfig.MIN_INTERVAL_TICKS.get());
      int max = PhantomStepsHauntedBridge.scaleIntervalTicks(
         Math.max(PhantomStepsConfig.MIN_INTERVAL_TICKS.get(), PhantomStepsConfig.MAX_INTERVAL_TICKS.get())
      );
      if (min == Integer.MAX_VALUE || max == Integer.MAX_VALUE) {
         return Integer.MAX_VALUE;
      }
      int lo = Math.min(min, max);
      int hi = Math.max(min, max);
      return randomInclusive(random, lo, hi);
   }

   private static void scheduleShortRetry(UUID id, long gameTime, RandomSource random) {
      NEXT_SEQUENCE_GAME_TIME.put(id, gameTime + computeNextDelayTicks(false, SHORT_RETRY_MIN_TICKS, SHORT_RETRY_MAX_TICKS, random));
   }

   public static int computeNextDelayTicks(boolean started, int minIntervalTicks, int maxIntervalTicks, RandomSource random) {
      if (!started) {
         return randomInclusive(random, SHORT_RETRY_MIN_TICKS, SHORT_RETRY_MAX_TICKS);
      }
      int lo = Math.min(minIntervalTicks, maxIntervalTicks);
      int hi = Math.max(minIntervalTicks, maxIntervalTicks);
      return randomInclusive(random, lo, hi);
   }

   static boolean hasPendingSteps(UUID id) {
      Deque<PendingStep> queue = PENDING_STEPS.get(id);
      return queue != null && !queue.isEmpty();
   }

   /** Moves the next random sequence back if it would come sooner. */
   static void keepSilentUntil(UUID id, long gameTime) {
      NEXT_SEQUENCE_GAME_TIME.computeIfPresent(id, (unused, next) -> Math.max(next, gameTime));
   }

   static boolean isQuietMoment(ServerLevel level, ServerPlayer player) {
      return !player.isSpectator()
         && !player.isSleeping()
         && player.containerMenu == player.inventoryMenu
         && hasBeenOutOfCombat(player)
         && !player.hasEffect(MobEffects.DARKNESS)
         && level.getEntitiesOfClass(
            Warden.class,
            player.getBoundingBox().inflate(WARDEN_SUPPRESSION_RADIUS),
            Warden::isAlive
         ).isEmpty();
   }

   private static boolean hasBeenOutOfCombat(ServerPlayer player) {
      int lastHurtTick = player.getLastHurtByMobTimestamp();
      return lastHurtTick <= 0 || player.tickCount - lastHurtTick >= COMBAT_QUIET_TICKS;
   }

   static int randomInclusive(RandomSource random, int min, int max) {
      long range = (long) max - min + 1L;
      return min + (int) Math.floorMod(random.nextLong(), range);
   }

   /**
    * Pre-validates up to 12 candidate paths (including tighter OneBlock fallback radii 2.0..maxRadius)
    * requiring at least 2 grounded steps before queuing. Returns false if no valid ground exists.
    */
   public static boolean startPhantomWalk(ServerLevel level, ServerPlayer player, long gameTime, int forcedStepCount) {
      return startPhantomWalk(level, player, gameTime, forcedStepCount, WalkMode.AUTO);
   }

   public static boolean startPhantomWalk(ServerLevel level, ServerPlayer player, long gameTime, int forcedStepCount, WalkMode mode) {
      RandomSource random = player.getRandom();
      double minRadius = PhantomStepsConfig.MIN_RADIUS.get();
      double maxRadius = Math.max(minRadius, PhantomStepsConfig.MAX_RADIUS.get());
      int baseY = player.getBlockY();
      int stepCount = forcedStepCount > 0
         ? forcedStepCount
         : MIN_STEPS_PER_SEQUENCE + random.nextInt(MAX_STEPS_PER_SEQUENCE - MIN_STEPS_PER_SEQUENCE + 1);

      // 6B: Upstairs / attic / roof footsteps (solid walkable surface 3..5 blocks overhead)
      boolean tryUpstairs = mode == WalkMode.UPSTAIRS
         || (mode == WalkMode.AUTO && random.nextDouble() < PhantomStepsConfig.UPSTAIRS_CHANCE.get());
      if (tryUpstairs) {
         List<BlockPos> upstairs = findUpstairsSteps(level, player, random, Math.max(3, stepCount));
         if (upstairs != null) {
            queueExactSteps(level, player, gameTime, random, upstairs, true);
            return true;
         }
         if (mode == WalkMode.UPSTAIRS) {
            return false;
         }
      }

      // 6B: Approaching footsteps behind player (starts ~7.5..9 b behind, stops dead ~3.2 b away)
      boolean tryApproach = mode == WalkMode.APPROACH
         || (mode == WalkMode.AUTO && random.nextDouble() < PhantomStepsConfig.APPROACHING_CHANCE.get());
      if (tryApproach) {
         List<BlockPos> approach = findApproachingSteps(level, player, random, Math.max(3, stepCount), maxRadius);
         if (approach != null) {
            queueExactSteps(level, player, gameTime, random, approach, false);
            return true;
         }
         if (mode == WalkMode.APPROACH) {
            return false;
         }
      }

      Vec3 look = player.getLookAngle();
      double backAngle = Math.atan2(-look.z, -look.x);

      List<BlockPos> bestGroundedSteps = null;

      for (int attempt = 0; attempt < MAX_CANDIDATE_ATTEMPTS; attempt++) {
         boolean compactFallback = attempt >= 6;
         double loR = compactFallback ? 2.0 : minRadius;
         double hiR = compactFallback ? Math.max(2.5, Math.min(maxRadius, 5.5)) : maxRadius;
         double distance = loR + random.nextDouble() * Math.max(0.1, hiR - loR);

         // Favor behind the player's back on first half of attempts, full 360° on fallback
         double offsetAngle = (attempt % 2 == 0)
            ? backAngle + Math.toRadians((random.nextDouble() * 2.0 - 1.0) * 65.0)
            : random.nextDouble() * Math.PI * 2.0;

         double anchorX = player.getX() + Math.cos(offsetAngle) * distance;
         double anchorZ = player.getZ() + Math.sin(offsetAngle) * distance;
         double walkAngle = compactFallback
            ? Math.atan2(player.getZ() - anchorZ, player.getX() - anchorX) + Math.toRadians((random.nextDouble() * 2.0 - 1.0) * 55.0)
            : random.nextDouble() * Math.PI * 2.0;
         double dirX = Math.cos(walkAngle);
         double dirZ = Math.sin(walkAngle);

         List<BlockPos> grounded = new ArrayList<>(stepCount);
         double stride = compactFallback ? 1.15 : STEP_DISTANCE;
         for (int i = 0; i < stepCount; i++) {
            int stepX = (int) Math.floor(anchorX + dirX * stride * i);
            int stepZ = (int) Math.floor(anchorZ + dirZ * stride * i);
            BlockPos g = findGroundPos(level, stepX, baseY, stepZ);
            if (g != null) {
               grounded.add(g);
            }
         }

         if (grounded.size() >= 2) {
            bestGroundedSteps = grounded;
            break;
         }
      }

      if (bestGroundedSteps == null) {
         return false;
      }

      queueExactSteps(level, player, gameTime, random, bestGroundedSteps, false);
      return true;
   }

   private static void queueExactSteps(
      ServerLevel level, ServerPlayer player, long gameTime, RandomSource random, List<BlockPos> positions, boolean upstairs
   ) {
      Deque<PendingStep> queue = PENDING_STEPS.computeIfAbsent(player.getUUID(), unused -> new ArrayDeque<>());
      long stepTime = gameTime;
      double sumX = 0.0;
      double sumZ = 0.0;
      for (int i = 0; i < positions.size(); i++) {
         if (i > 0) {
            stepTime += BASE_STEP_INTERVAL_TICKS + random.nextInt(STEP_INTERVAL_JITTER_TICKS * 2 + 1) - STEP_INTERVAL_JITTER_TICKS;
         }
         BlockPos p = positions.get(i);
         sumX += p.getX() + 0.5;
         sumZ += p.getZ() + 0.5;
         queue.addLast(new PendingStep(level, stepTime, p.getX(), p.getZ(), p.getY(), upstairs));
      }
      double cx = sumX / positions.size();
      double cz = sumZ / positions.size();
      ACTIVE_SEQUENCE_CONTEXT.put(player.getUUID(), new SequenceContext(player.getYRot(), cx, cz, upstairs));
   }

   private static List<BlockPos> findApproachingSteps(
      ServerLevel level, ServerPlayer player, RandomSource random, int stepCount, double maxRadius
   ) {
      Vec3 look = player.getLookAngle();
      double backAngle = Math.atan2(-look.z, -look.x);
      int baseY = player.getBlockY();
      double startDist = Math.max(5.5, Math.min(maxRadius + 1.0, 8.5));
      double endDist = 3.2;
      double stepDelta = (startDist - endDist) / Math.max(1, stepCount - 1);

      for (int attempt = 0; attempt < 6; attempt++) {
         double angle = backAngle + Math.toRadians((random.nextDouble() * 2.0 - 1.0) * 40.0);
         List<BlockPos> found = new ArrayList<>(stepCount);
         for (int i = 0; i < stepCount; i++) {
            double dist = startDist - stepDelta * i;
            int sx = (int) Math.floor(player.getX() + Math.cos(angle) * dist);
            int sz = (int) Math.floor(player.getZ() + Math.sin(angle) * dist);
            BlockPos g = findGroundPos(level, sx, baseY, sz);
            if (g != null) {
               found.add(g);
            }
         }
         if (found.size() >= 3) {
            return found;
         }
      }
      return null;
   }

   private static List<BlockPos> findUpstairsSteps(ServerLevel level, ServerPlayer player, RandomSource random, int stepCount) {
      int baseY = player.getBlockY();
      for (int attempt = 0; attempt < 6; attempt++) {
         double startAngle = random.nextDouble() * Math.PI * 2.0;
         double walkAngle = startAngle + Math.PI * 0.5 + (random.nextDouble() - 0.5) * 0.9;
         double anchorX = player.getX() + Math.cos(startAngle) * (1.2 + random.nextDouble() * 2.4);
         double anchorZ = player.getZ() + Math.sin(startAngle) * (1.2 + random.nextDouble() * 2.4);
         List<BlockPos> found = new ArrayList<>(stepCount);
         for (int i = 0; i < stepCount; i++) {
            int sx = (int) Math.floor(anchorX + Math.cos(walkAngle) * 1.35 * i);
            int sz = (int) Math.floor(anchorZ + Math.sin(walkAngle) * 1.35 * i);
            BlockPos floor = findOverheadFloorPos(level, sx, baseY, sz);
            if (floor != null) {
               found.add(floor);
            }
         }
         if (found.size() >= 2) {
            return found;
         }
      }
      return null;
   }

   private static BlockPos findOverheadFloorPos(ServerLevel level, int x, int playerY, int z) {
      for (int dy = 3; dy <= 5; dy++) {
         BlockPos pos = new BlockPos(x, playerY + dy, z);
         if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) {
            continue;
         }
         BlockState floor = level.getBlockState(pos);
         BlockPos above1 = pos.above();
         BlockPos above2 = pos.above(2);
         if (floor.isFaceSturdy(level, pos, Direction.UP)
            && level.getBlockState(above1).getCollisionShape(level, above1).isEmpty()
            && level.getBlockState(above2).getCollisionShape(level, above2).isEmpty()) {
            return pos;
         }
      }
      return null;
   }

   private static void processPendingSteps(ServerLevel level, ServerPlayer player, long gameTime) {
      UUID id = player.getUUID();
      Deque<PendingStep> queue = PENDING_STEPS.get(id);
      if (queue == null || queue.isEmpty()) {
         ACTIVE_SEQUENCE_CONTEXT.remove(id);
         return;
      }

      // 6A: Stop-When-You-Turn — turning quickly toward active steps cuts remaining footsteps dead-silent!
      SequenceContext ctx = ACTIVE_SEQUENCE_CONTEXT.get(id);
      if (ctx != null && !ctx.upstairs() && PhantomStepsConfig.STOP_WHEN_PLAYER_TURNS.get()) {
         double threshold = PhantomStepsConfig.TURN_STOP_ANGLE_DEGREES.get();
         if (shouldStopOnTurn(ctx.initialYawDeg(), player.getYRot(), player.getX(), player.getZ(), ctx.centerX(), ctx.centerZ(), threshold)) {
            queue.clear();
            ACTIVE_SEQUENCE_CONTEXT.remove(id);
            return;
         }
      }

      while (!queue.isEmpty() && queue.peekFirst().triggerGameTime() <= gameTime) {
         PendingStep step = queue.pollFirst();
         if (step.level() == level) {
            playStepIfGrounded(level, step);
         }
      }
      if (queue.isEmpty()) {
         ACTIVE_SEQUENCE_CONTEXT.remove(id);
      }
   }

   public static boolean shouldStopOnTurn(
      float initialYawDeg, float currentYawDeg, double playerX, double playerZ, double sourceX, double sourceZ, double thresholdDeg
   ) {
      double yawDelta = Math.abs(wrapDegrees(currentYawDeg - initialYawDeg));
      if (yawDelta < thresholdDeg) {
         return false;
      }
      double dx = sourceX - playerX;
      double dz = sourceZ - playerZ;
      if (dx * dx + dz * dz < 0.25) {
         return true;
      }
      double lookRad = Math.toRadians(currentYawDeg);
      double lookX = -Math.sin(lookRad);
      double lookZ = Math.cos(lookRad);
      double dist = Math.hypot(dx, dz);
      double dot = (lookX * dx + lookZ * dz) / dist;
      return dot >= Math.cos(Math.toRadians(60.0));
   }

   private static double wrapDegrees(double deg) {
      double v = deg % 360.0;
      if (v >= 180.0) {
         v -= 360.0;
      }
      if (v < -180.0) {
         v += 360.0;
      }
      return v;
   }

   private static void playStepIfGrounded(ServerLevel level, PendingStep step) {
      BlockPos groundPos = step.upstairs()
         ? new BlockPos(step.x(), step.baseY(), step.z())
         : findGroundPos(level, step.x(), step.baseY(), step.z());
      if (groundPos != null && level.isInWorldBounds(groundPos) && level.isLoaded(groundPos)) {
         BlockState state = level.getBlockState(groundPos);
         if (!state.isFaceSturdy(level, groundPos, Direction.UP)) {
            return;
         }
         RandomSource random = level.getRandom();
         SoundType soundType = state.getSoundType(level, groundPos, null);
         SoundEvent stepSound = soundType.getStepSound();
         float volume = soundType.getVolume() * STEP_VOLUME_SCALE * PhantomStepsConfig.VOLUME.get().floatValue();
         float pitch = soundType.getPitch() * (0.9F + random.nextFloat() * 0.2F);
         if (step.upstairs()) {
            volume *= 0.84F;
            pitch *= 0.88F;
         }
         level.playSound(null, groundPos.getX() + 0.5, groundPos.getY() + 1.0, groundPos.getZ() + 0.5, stepSound, SoundSource.AMBIENT, volume, pitch);
      }
   }

   public static BlockPos findGroundPos(ServerLevel level, int x, int baseY, int z) {
      for (int dy = SEARCH_ABOVE; dy >= -SEARCH_BELOW; dy--) {
         BlockPos pos = new BlockPos(x, baseY + dy, z);
         if (level.isInWorldBounds(pos) && level.isLoaded(pos)) {
            BlockState state = level.getBlockState(pos);
            BlockPos abovePos = pos.above();
            BlockState aboveState = level.getBlockState(abovePos);
            if (state.isFaceSturdy(level, pos, Direction.UP) && aboveState.getCollisionShape(level, abovePos).isEmpty()) {
               return pos;
            }
         }
      }
      return null;
   }

   public enum WalkMode {
      AUTO,
      APPROACH,
      UPSTAIRS
   }

   private record SequenceContext(float initialYawDeg, double centerX, double centerZ, boolean upstairs) {
   }

   private record PendingStep(ServerLevel level, long triggerGameTime, int x, int z, int baseY, boolean upstairs) {
   }
}
