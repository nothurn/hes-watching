package com.horrortricks.phantomsteps;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.VanillaGameEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import net.neoforged.neoforge.network.registration.NetworkPayloadSetup;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * Players here are real server players that send movement packets like a real game does, on a connection that keeps every answer.
 * Most tests run their own clock within one tick.
 */
@GameTestHolder(PhantomStepsMod.MOD_ID)
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = PhantomStepsMod.MOD_ID)
public final class PhantomStepsGameTests {
   private static final double WALKING = 0.2158;
   private static final float EAST = -90.0F;
   private static final float WEST = 90.0F;
   private static final List<UUID> REAL_STEPS = new ArrayList<>();

   private PhantomStepsGameTests() {
   }

   @SubscribeEvent
   public static void onGameEvent(VanillaGameEvent event) {
      if (event.getVanillaEvent().is(GameEvent.STEP) && event.getCause() instanceof ServerPlayer player) {
         REAL_STEPS.add(player.getUUID());
      }
   }

   // One step too many

   @GameTest(template = "strip")
   public static void followsInRhythmAndStopsOneStepLate(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         // Nobody walks in the very first tick after joining, so both sides count from the same place.
         walker.stand(1);
         walker.walk(28.0, EAST);
         long stopped = walker.time;
         List<Heard> along = List.copyOf(walker.heard);
         walker.stand(100);

         check(along.size() >= 8, "expected company for most of the way, heard " + along.size());
         for (Heard sound : along) {
            check(walker.ownSteps.contains(sound.time - 2), "step at " + sound.time + " does not belong to a step of the player " + walker.ownSteps);
            check(Math.abs(sound.distance - 8.0) < 0.7, "walks along at distance " + sound.distance);
         }
         int missed = (int) walker.ownSteps.stream().filter(step -> step >= along.getFirst().time - 2).count() - along.size();
         List<Heard> late = walker.heard.subList(along.size(), walker.heard.size()).stream().filter(sound -> sound.time > stopped + 2).toList();
         check(missed <= 1, "steps of the player without an answer: " + missed);
         check(late.size() == 1, "steps after stopping: " + late.size());
         Heard extra = late.getFirst();
         check(extra.time - stopped >= 4 && extra.time - stopped <= 14, "came " + (extra.time - stopped) + " ticks after stopping");
         check(Math.abs(extra.distance - 6.33) < 0.3, "last step at distance " + extra.distance);
         check(walker.heard.stream().allMatch(sound -> sound.behind), "a step was not behind the player");
         check(
            walker.heard.stream().allMatch(sound -> sound.sound.equals(SoundEvents.SNOW_STEP.getLocation())), "wrong ground: " + walker.heard
         );
         check(walker.heard.stream().allMatch(sound -> sound.volume <= 0.33F), "too loud");
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void threeStepsComeCloser(GameTestHelper helper) {
      floor(helper, Blocks.STONE);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 3, walker.time);
         walker.walk(28.0, EAST);
         long stopped = walker.time;
         walker.stand(100);
         List<Heard> late = walker.heard.stream().filter(sound -> sound.time > stopped + 2).toList();
         check(late.size() == 3, "steps after stopping: " + late.size());
         double[] expected = {6.33, 4.67, 3.0};
         for (int i = 0; i < 3; i++) {
            check(Math.abs(late.get(i).distance - expected[i]) < 0.3, "step " + i + " at distance " + late.get(i).distance);
         }
         check(late.stream().allMatch(sound -> sound.sound.equals(SoundEvents.STONE_STEP.getLocation())), "wrong ground: " + late);
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void soundComesFromTheGroundBehind(GameTestHelper helper) {
      floor(helper, Blocks.STONE);
      for (int x = 24; x < 48; x++) {
         for (int z = 0; z < 9; z++) {
            helper.setBlock(x, 1, z, Blocks.OAK_PLANKS);
         }
      }
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         walker.walk(26.0, EAST);
         check(walker.player.getOnPos().equals(helper.absolutePos(new BlockPos(28, 1, 4))), "test setup: " + walker.player.getOnPos());
         walker.stand(40);
         check(walker.heard.getLast().sound.equals(SoundEvents.STONE_STEP.getLocation()), "heard the ground of the player: " + walker.heard.getLast());
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void turningAroundMeansSilence(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 3, walker.time);
         walker.walk(24.0, EAST);
         int before = walker.heard.size();
         check(before >= 3, "test setup: nobody followed");
         walker.player.setYRot(WEST);
         walker.stand(100);
         check(walker.heard.size() == before, "still heard " + (walker.heard.size() - before) + " steps after turning around");
         checkEndOfTrack(walker);
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void onlyFollowsOnFoot(GameTestHelper helper) {
      floor(helper, Blocks.STONE);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         walker.player.getAbilities().flying = true;
         walker.walk(20.0, EAST);
         walker.stand(40);
         check(walker.heard.isEmpty(), "followed a flying player");
         walker.player.getAbilities().flying = false;
         walker.player.setShiftKeyDown(true);
         walker.walk(20.0, WEST);
         walker.stand(100);
         check(walker.heard.isEmpty(), "followed a sneaking player");
      }
      helper.succeed();
   }

   @GameTest(template = "field")
   public static void givesUpWhenThePlayerNeverStops(GameTestHelper helper) {
      for (int x = 0; x < 26; x++) {
         for (int z = 0; z < 26; z++) {
            helper.setBlock(x, 1, z, Blocks.SNOW_BLOCK);
         }
      }
      double radius = 10.0;
      // Starts at the northern edge of a circle and walks around it to the right.
      try (Walker walker = new Walker(helper, true, 13.0, 2.0, 13.0 - radius)) {
         makeDue(walker);
         PhantomStepsProgress progress = PhantomStepsProgress.get(helper.getLevel().getServer());
         UUID id = walker.player.getUUID();
         float yaw = EAST;
         long gaveUp = 0L;
         for (int i = 0; i < 260.0 / WALKING; i++) {
            yaw += (float) Math.toDegrees(WALKING / radius);
            boolean before = PhantomStepsFollow.isFollowing(id);
            walker.step(PhantomStepsFootprint.offset(yaw, WALKING, 0.0), yaw);
            if (before && !PhantomStepsFollow.isFollowing(id)) {
               gaveUp = walker.time;
            }
         }
         check(gaveUp > 0L, "never stopped following");
         check(walker.heard.size() == PhantomStepsFollow.MAX_HEARD_STEPS, "steps in a row: " + walker.heard.size());
         check(progress.days(id) == 0, "counted although the player did not stop");
         long pause = progress.nextTime(id) - gaveUp;
         check(pause >= 3600L && pause <= 7200L, "next try after " + pause + " ticks");
         check(walker.prints.size() > 60, "prints on a curve: " + walker.prints.size());
         Vec3 middle = helper.absoluteVec(new Vec3(13.0, 2.0, 13.0));
         for (PhantomStepsFootprint print : walker.prints) {
            double off = Math.abs(Math.hypot(print.x() - middle.x, print.z() - middle.z) - radius);
            check(off < 0.45, "a print lies " + off + " blocks beside the way of the player");
         }
      }
      helper.succeed();
   }

   // When it happens

   @GameTest(template = "strip")
   public static void waitsForItsTimeAndCountsDays(GameTestHelper helper) {
      floor(helper, Blocks.STONE);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         UUID id = walker.player.getUUID();
         PhantomStepsProgress progress = PhantomStepsProgress.get(helper.getLevel().getServer());
         walker.auto = true;
         walker.time = 5L * PhantomStepsProgress.DAY_TICKS;
         walker.walk(20.0, EAST);
         long first = progress.nextTime(id) - walker.time;
         check(first > 23000L && first <= 48000L, "first date in " + first + " ticks");
         walker.time += PhantomStepsFollow.QUIET_AFTER_JOIN_TICKS;
         walker.walk(20.0, WEST);
         walker.stand(20);
         check(walker.heard.isEmpty(), "somebody came before the time");
         walker.walk(20.0, EAST);

         // Due, but the player has only just joined.
         PhantomStepsFollow.forget(id);
         progress.setNextTime(id, 1L);
         walker.walk(20.0, WEST);
         walker.stand(20);
         check(walker.heard.isEmpty(), "somebody came right after joining");

         walker.time += PhantomStepsFollow.QUIET_AFTER_JOIN_TICKS;
         walker.walk(20.0, EAST);
         walker.stand(40);
         check(!walker.heard.isEmpty(), "nobody came although it was time");
         check(progress.days(id) == 1, "days: " + progress.days(id));
         long next = progress.nextTime(id) - walker.time;
         check(next > 23000L && next <= 48000L, "next date in " + next + " ticks");

         // Same day once more: no further progress. Next day: one more.
         progress.setNextTime(id, 1L);
         walker.walk(20.0, WEST);
         walker.stand(40);
         check(progress.days(id) == 1, "counted twice on one day: " + progress.days(id));
         progress.setNextTime(id, 1L);
         walker.time += PhantomStepsProgress.DAY_TICKS;
         walker.walk(20.0, EAST);
         walker.stand(40);
         check(progress.days(id) == 2, "days after the next day: " + progress.days(id));

         // Two days are behind the player, so now there are two steps too many.
         progress.setNextTime(id, 1L);
         walker.walk(20.0, WEST);
         long stopped = walker.time;
         walker.stand(60);
         long late = walker.heard.stream().filter(sound -> sound.time > stopped + 2).count();
         check(late == 2, "steps too many on the third day: " + late);
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void hauntedCoreCanForbidIt(GameTestHelper helper) {
      floor(helper, Blocks.STONE);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         makeDue(walker);
         walker.auto = false;
         walker.walk(20.0, EAST);
         walker.stand(40);
         check(walker.heard.isEmpty(), "started although it is not allowed");
         walker.auto = true;
         walker.walk(20.0, WEST);
         int before = walker.heard.size();
         check(before > 0, "test setup: nobody followed");
         walker.auto = false;
         walker.stand(40);
         check(walker.heard.size() == before, "went on although it is not allowed any more");
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void switchesTurnItOff(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsConfig.ONE_STEP_TOO_MANY.set(false);
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         walker.walk(20.0, EAST);
         walker.stand(40);
         check(walker.heard.isEmpty() && walker.prints.isEmpty(), "oneStepTooMany = false was ignored");
         PhantomStepsConfig.ONE_STEP_TOO_MANY.set(true);

         PhantomStepsConfig.FOOTPRINTS.set(false);
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         walker.walk(20.0, WEST);
         walker.stand(40);
         check(!walker.heard.isEmpty(), "footprints = false must not silence the steps");
         check(walker.prints.isEmpty(), "footprints = false was ignored");
         PhantomStepsTracks.receive(helper.getLevel(), List.of(new PhantomStepsFootprint(0.5, 0.0, 0.5, (byte) 0, true)), 1200);
         check(PhantomStepsTracks.all().isEmpty(), "footprints = false on the player's side was ignored");
      } finally {
         PhantomStepsConfig.ONE_STEP_TOO_MANY.set(true);
         PhantomStepsConfig.FOOTPRINTS.set(true);
         PhantomStepsTracks.clear();
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void everyPlayerIsAlone(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      try (Walker followed = new Walker(helper, true, 2.5); Walker friend = new Walker(helper, true, 2.5)) {
         PhantomStepsProgress progress = PhantomStepsProgress.get(helper.getLevel().getServer());
         makeDue(followed);
         friend.time = followed.time;
         friend.auto = true;
         progress.setNextTime(friend.player.getUUID(), friend.time + 40000L);
         for (int i = 0; i < 100; i++) {
            followed.step(new Vec3(WALKING, 0.0, 0.0), EAST);
            friend.step(new Vec3(WALKING, 0.0, 0.0), EAST);
         }
         followed.stand(40);
         friend.stand(40);
         check(!followed.heard.isEmpty() && !followed.prints.isEmpty(), "test setup: nobody followed");
         check(friend.heard.isEmpty() && friend.prints.isEmpty(), "the friend noticed something as well");
         check(progress.days(followed.player.getUUID()) == 1 && progress.days(friend.player.getUUID()) == 0, "progress is shared");
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void progressSurvivesSaving(GameTestHelper helper) {
      ServerLevel level = helper.getLevel();
      UUID first = UUID.randomUUID();
      UUID second = UUID.randomUUID();
      PhantomStepsProgress progress = new PhantomStepsProgress();
      RandomSource random = RandomSource.create(7L);
      for (int day = 3; day < 8; day++) {
         progress.completed(first, day * PhantomStepsProgress.DAY_TICKS + 10L, random);
      }
      progress.setNextTime(second, 777L);
      check(progress.isDirty(), "the world would not save it");
      CompoundTag saved = progress.save(new CompoundTag(), level.registryAccess());
      PhantomStepsProgress loaded = PhantomStepsProgress.load(saved, level.registryAccess());
      check(loaded.days(first) == 5 && loaded.nextTime(first) == progress.nextTime(first), "first player: " + saved);
      check(loaded.days(second) == 0 && loaded.nextTime(second) == 777L, "second player: " + saved);
      loaded.completed(first, 7L * PhantomStepsProgress.DAY_TICKS + 5000L, random);
      check(loaded.days(first) == 5, "the last day was forgotten");
      check(PhantomStepsProgress.load(new CompoundTag(), level.registryAccess()).days(first) == 0, "an empty file must work");
      check(PhantomStepsProgress.get(level.getServer()) == PhantomStepsProgress.get(level.getServer()), "not kept with the world");
      helper.succeed();
   }

   // OneBlock

   @GameTest(template = "strip")
   public static void smallIslandStaysQuiet(GameTestHelper helper) {
      for (int x = 2; x < 5; x++) {
         for (int z = 3; z < 6; z++) {
            helper.setBlock(x, 3, z, Blocks.SNOW_BLOCK);
         }
      }
      try (Walker walker = new Walker(helper, true, 3.0, 4.0, 4.5)) {
         makeDue(walker);
         for (int round = 0; round < 12; round++) {
            walker.walk(1.5, EAST);
            walker.walk(1.5, WEST);
         }
         walker.stand(40);
         check(walker.ownSteps.size() > 10, "test setup: " + walker.ownSteps.size() + " steps");
         check(walker.heard.isEmpty() && walker.prints.isEmpty(), "somebody walked where nobody can walk");
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void narrowBridgeCarriesWholePrints(GameTestHelper helper) {
      for (int x = 0; x < 48; x++) {
         helper.setBlock(x, 3, 4, Blocks.SNOW_BLOCK);
      }
      try (Walker walker = new Walker(helper, true, 2.5, 4.0, 4.25)) {
         PhantomStepsFollow.request(walker.player, 2, walker.time);
         walker.walk(28.0, EAST);
         walker.stand(60);
         int bridge = helper.absolutePos(new BlockPos(0, 3, 4)).getZ();
         long left = walker.prints.stream().filter(PhantomStepsFootprint::left).count();
         check(left >= 7 && walker.prints.size() - left >= 7, "prints on the bridge: " + left + " left, " + walker.prints.size() + " in all");
         for (PhantomStepsFootprint print : walker.prints) {
            check(!print.left() || print.z() < bridge + 0.45, "left foot on the right side: " + print);
            for (int corner = 0; corner < 4; corner++) {
               Vec3 point = print.corner(corner, PhantomStepsFootprint.HALF_LENGTH, PhantomStepsFootprint.HALF_WIDTH);
               check(Mth.floor(point.z) == bridge, "a print hangs over the edge: " + print);
            }
         }
      }
      helper.succeed();
   }

   // Footprints

   @GameTest(template = "strip")
   public static void bareFeetLeftAndRightEndThreeBlocksBehind(GameTestHelper helper) {
      floor(helper, Blocks.SAND);
      try (Walker walker = new Walker(helper, true, 2.5)) {
         PhantomStepsFollow.request(walker.player, 1, walker.time);
         walker.walk(28.0, EAST);
         walker.stand(60);
         double groundY = helper.absoluteVec(new Vec3(0.0, 2.0, 0.0)).y;
         List<PhantomStepsFootprint> track = walker.prints.subList(0, walker.prints.size() - 2);
         check(track.size() > 10, "prints: " + track.size());
         for (int i = 0; i < track.size(); i++) {
            PhantomStepsFootprint print = track.get(i);
            check(Math.abs(print.y() - groundY) < 1.0E-6, "print does not lie on the sand: " + print);
            check(print.direction() == 12, "print does not point to where the player went: " + print);
            check(print.left() == print.z() < walker.player.getZ(), "left and right are swapped: " + print);
            if (i > 0) {
               check(print.left() != track.get(i - 1).left(), "two times the same foot in a row");
               check(Math.abs(print.x() - track.get(i - 1).x() - 0.83) < 0.05, "uneven steps");
            }
         }
         checkEndOfTrack(walker);
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void withoutTheModOnlyTheStepsRemain(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      try (Walker walker = new Walker(helper, false, 2.5)) {
         PhantomStepsFollow.request(walker.player, 2, walker.time);
         walker.walk(28.0, EAST);
         walker.stand(60);
         check(walker.heard.size() > 8, "steps without the mod: " + walker.heard.size());
         check(walker.prints.isEmpty(), "sent footprints to a player who cannot read them");
         check(PhantomStepsFollow.showFootprints(helper.getLevel(), walker.player) == 0, "the command claims to have shown footprints");
      }
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void onlySoftGroundShowsPrints(GameTestHelper helper) {
      Block[] ground = {Blocks.SNOW_BLOCK, Blocks.SAND, Blocks.RED_SAND, Blocks.MUD, Blocks.STONE, Blocks.GRASS_BLOCK};
      boolean[] soft = {true, true, true, true, false, false};
      for (int i = 0; i < ground.length; i++) {
         helper.setBlock(i * 2, 1, 4, ground[i]);
         check((printOn(helper, i * 2, 2.0, 4) != null) == soft[i], "wrong for " + ground[i]);
      }
      helper.setBlock(20, 1, 4, Blocks.GRASS_BLOCK);
      helper.setBlock(20, 2, 4, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, 3));
      PhantomStepsFootprint inSnow = printOn(helper, 20, 2.25, 4);
      check(inSnow != null && Math.abs(inSnow.y() - helper.absoluteVec(new Vec3(0.0, 2.375, 0.0)).y) < 1.0E-6, "not on top of thin snow: " + inSnow);
      helper.setBlock(24, 1, 4, Blocks.SAND);
      helper.setBlock(24, 2, 4, Blocks.DEAD_BUSH);
      check(printOn(helper, 24, 2.0, 4) == null, "print below a plant");

      // Far away nothing is loaded and nothing may be loaded for a print.
      ServerLevel level = helper.getLevel();
      check(PhantomStepsFootprint.find(level, new Vec3(900000.5, 64.0, 900000.5), 0.0F, true) == null, "print in a chunk that is not there");
      check(!level.hasChunk(900000 >> 4, 900000 >> 4), "loaded a chunk for a print");
      helper.succeed();
   }

   @GameTest(template = "strip")
   public static void printsVanishWithTheGroundAndFade(GameTestHelper helper) {
      ServerLevel level = helper.getLevel();
      List<PhantomStepsFootprint> prints = new ArrayList<>();
      for (int x = 0; x < 6; x += 2) {
         helper.setBlock(x, 1, 4, Blocks.SNOW_BLOCK);
         prints.add(printOn(helper, x, 2.0, 4));
      }
      try {
         PhantomStepsTracks.clear();
         PhantomStepsTracks.receive(level, prints, 4800);
         PhantomStepsTracks.removeVanished(level);
         check(PhantomStepsTracks.all().size() == 3, "prints on good ground: " + PhantomStepsTracks.all().size());
         helper.setBlock(0, 1, 4, Blocks.AIR);
         PhantomStepsTracks.removeVanished(level);
         check(PhantomStepsTracks.all().size() == 2, "print stays in the air");
         helper.setBlock(2, 2, 4, Blocks.OAK_PLANKS);
         PhantomStepsTracks.removeVanished(level);
         check(PhantomStepsTracks.all().size() == 1, "print stays inside a block");

         PhantomStepsTracks.Track track = PhantomStepsTracks.all().getFirst();
         check(track.strength(track.madeAt()) == 1.0F && track.strength(track.madeAt() + 3000L) == 1.0F, "fades too early");
         float fading = track.strength(track.madeAt() + 4000L);
         check(fading > 0.3F && fading < 0.7F, "does not fade slowly: " + fading);
         check(track.strength(track.madeAt() + 4800L) == 0.0F, "never gone");
         PhantomStepsTracks.clear();
         PhantomStepsTracks.receive(level, prints.subList(2, 3), 0);
         check(PhantomStepsTracks.all().isEmpty(), "print without a lifetime");
      } finally {
         PhantomStepsTracks.clear();
      }
      helper.succeed();
   }

   // The whole way through the real server tick

   @GameTest(template = "strip", timeoutTicks = 300)
   public static void commandWorksInTheRunningGame(GameTestHelper helper) {
      floor(helper, Blocks.SNOW_BLOCK);
      Walker walker = new Walker(helper, true, 2.5);
      String name = walker.player.getGameProfile().getName();
      ServerLevel level = helper.getLevel();
      var source = walker.player.createCommandSourceStack().withPermission(2);
      level.getServer().getCommands().performPrefixedCommand(source, "phantomsteps trigger extra_step " + name + " 2");
      long start = level.getGameTime();
      long stop = start + 110L;
      helper.onEachTick(() -> {
         if (level.getGameTime() < stop) {
            walker.sendMovement(new Vec3(WALKING, 0.0, 0.0), EAST);
         } else {
            walker.sendMovement(Vec3.ZERO, EAST);
         }
         walker.player.connection.tick();
         walker.time = level.getGameTime();
         walker.readPackets();
      });
      helper.runAtTickTime(200L, () -> {
         try {
            List<Heard> late = walker.heard.stream().filter(sound -> sound.time > stop + 3L).toList();
            check(walker.heard.size() - late.size() >= 3, "nobody walked along");
            check(late.size() == 2, "steps after stopping: " + late.size());
            checkEndOfTrack(walker);
            walker.prints.clear();
            level.getServer().getCommands().performPrefixedCommand(source, "phantomsteps trigger footprints");
            walker.readPackets();
            check(walker.prints.size() > 8, "prints from the command: " + walker.prints.size());
            checkEndOfTrack(walker);
            check(walker.messages.size() == 2, "answers: " + walker.messages);
            for (TranslatableContents message : walker.messages) {
               check(message.getFallback() != null, "a player without the mod would read " + message.getKey());
            }
            helper.succeed();
         } finally {
            walker.close();
         }
      });
   }

   // Helpers

   private static void check(boolean condition, String message) {
      if (!condition) {
         throw new GameTestAssertException(message);
      }
   }

   private static void floor(GameTestHelper helper, Block block) {
      for (int x = 0; x < 48; x++) {
         for (int z = 0; z < 9; z++) {
            helper.setBlock(x, 1, z, block);
         }
      }
   }

   private static void makeDue(Walker walker) {
      walker.auto = true;
      walker.stand(1);
      walker.time += PhantomStepsFollow.QUIET_AFTER_JOIN_TICKS;
      PhantomStepsProgress.get(walker.player.server).setNextTime(walker.player.getUUID(), 1L);
   }

   private static PhantomStepsFootprint printOn(GameTestHelper helper, int x, double y, int z) {
      Vec3 point = helper.absoluteVec(new Vec3(x + 0.5, y, z + 0.5));
      return PhantomStepsFootprint.find(helper.getLevel(), point, 0.0F, true);
   }

   /** Two feet side by side, three blocks away and pointing at the player, and nothing closer than that. */
   private static void checkEndOfTrack(Walker walker) {
      check(walker.prints.size() >= 2, "no prints at all");
      Vec3 player = walker.player.position();
      double closest = Double.MAX_VALUE;
      Set<Boolean> feet = new HashSet<>();
      for (PhantomStepsFootprint print : walker.prints) {
         double distance = Math.hypot(print.x() - player.x, print.z() - player.z);
         closest = Math.min(closest, distance);
         if (distance < 3.2) {
            feet.add(print.left());
            check(print.direction() == 12, "the last feet do not point at the player: " + print);
         }
      }
      check(closest >= 2.95 && closest < 3.15, "the track ends " + closest + " blocks behind the player");
      check(feet.size() == 2, "the last two feet do not stand side by side");
   }

   private record Heard(long time, ResourceLocation sound, double distance, boolean behind, float volume) {
   }

   private static final class Walker implements AutoCloseable {
      private final ServerPlayer player;
      private final EmbeddedChannel channel;
      private final List<Heard> heard = new ArrayList<>();
      private final List<Long> ownSteps = new ArrayList<>();
      private final List<PhantomStepsFootprint> prints = new ArrayList<>();
      private final List<TranslatableContents> messages = new ArrayList<>();
      private long time;
      private boolean auto;

      private Walker(GameTestHelper helper, boolean hasMod, double x) {
         this(helper, hasMod, x, 2.0, 4.5);
      }

      private Walker(GameTestHelper helper, boolean hasMod, double x, double y, double z) {
         ServerLevel level = helper.getLevel();
         CommonListenerCookie cookie = CommonListenerCookie.createInitial(
            new GameProfile(UUID.randomUUID(), "walker" + level.getRandom().nextInt(1000000)), false
         );
         this.player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
         Connection connection = new Connection(PacketFlow.SERVERBOUND);
         this.channel = new EmbeddedChannel(connection);
         NetworkRegistry.configureMockConnection(connection);
         if (!hasMod) {
            ChannelAttributes.setPayloadSetup(connection, NetworkPayloadSetup.empty());
         }
         level.getServer().getPlayerList().placeNewPlayer(connection, this.player, cookie);
         Vec3 start = helper.absoluteVec(new Vec3(x, y, z));
         this.readPackets();
         this.player.connection.teleport(start.x, start.y, start.z, EAST, 0.0F);
         this.readPackets();
         this.time = level.getGameTime();
         for (int i = 0; i < 5; i++) {
            this.sendMovement(Vec3.ZERO, EAST);
            this.player.connection.tick();
         }
         this.readPackets();
         this.messages.clear();
         check(this.player.onGround(), "test setup: the player does not stand on the ground");
      }

      private void walk(double blocks, float yaw) {
         Vec3 move = PhantomStepsFootprint.offset(yaw, WALKING, 0.0);
         for (int i = 0; i < Math.round(blocks / WALKING); i++) {
            this.step(move, yaw);
         }
      }

      private void stand(int ticks) {
         for (int i = 0; i < ticks; i++) {
            this.step(Vec3.ZERO, this.player.getYRot());
         }
      }

      private void step(Vec3 move, float yaw) {
         this.time++;
         REAL_STEPS.clear();
         this.sendMovement(move, yaw);
         // The same order as in the real server: first the levels, then the players.
         PhantomStepsFollow.tick(this.player.serverLevel(), this.player, this.time, this.auto);
         this.player.connection.tick();
         if (REAL_STEPS.contains(this.player.getUUID())) {
            this.ownSteps.add(this.time);
         }
         this.readPackets();
      }

      private void sendMovement(Vec3 move, float yaw) {
         Vec3 to = this.player.position().add(move);
         this.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.PosRot(to.x, to.y, to.z, yaw, 0.0F, true));
      }

      private void readPackets() {
         // During a server tick packets are collected first.
         this.channel.flushOutbound();
         for (Object packet = this.channel.readOutbound(); packet != null; packet = this.channel.readOutbound()) {
            if (packet instanceof ClientboundSoundPacket sound && sound.getSource() == SoundSource.AMBIENT) {
               double dx = blocks(sound, "x") - this.player.getX();
               double dz = blocks(sound, "z") - this.player.getZ();
               Vec3 look = PhantomStepsFootprint.offset(this.player.getYRot(), 1.0, 0.0);
               this.heard.add(
                  new Heard(
                     this.time, sound.getSound().value().getLocation(), Math.hypot(dx, dz), dx * look.x + dz * look.z < 0.0, sound.getVolume()
                  )
               );
            } else if (packet instanceof ClientboundCustomPayloadPacket custom
               && custom.payload() instanceof PhantomStepsNetworking.FootprintsPayload payload) {
               this.prints.addAll(payload.prints());
            } else if (packet instanceof ClientboundPlayerPositionPacket teleport) {
               this.player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(teleport.getId()));
            } else if (packet instanceof ClientboundSystemChatPacket chat && chat.content().getContents() instanceof TranslatableContents contents
               && contents.getKey().contains(PhantomStepsMod.MOD_ID)) {
               this.messages.add(contents);
            }
         }
      }

      /** The getters return a float, which is a whole block off as far out as the test server builds. */
      private static double blocks(ClientboundSoundPacket sound, String axis) {
         try {
            Field field = ClientboundSoundPacket.class.getDeclaredField(axis);
            field.setAccessible(true);
            return field.getInt(sound) / 8.0;
         } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
         }
      }

      @Override
      public void close() {
         this.player.server.getPlayerList().remove(this.player);
      }
   }
}
