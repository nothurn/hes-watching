package com.horrortricks.phantomsteps;

import com.mojang.logging.LogUtils;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.ModConfigSpec.BooleanValue;
import net.neoforged.neoforge.common.ModConfigSpec.Builder;
import net.neoforged.neoforge.common.ModConfigSpec.DoubleValue;
import net.neoforged.neoforge.common.ModConfigSpec.IntValue;

public final class PhantomStepsConfig {
   private static final int LEGACY_DEFAULT_MIN_INTERVAL_TICKS = 600;
   private static final int LEGACY_DEFAULT_MAX_INTERVAL_TICKS = 1600;
   private static final int PREVIOUS_DEFAULT_MIN_INTERVAL_TICKS = 1800;
   private static final int PREVIOUS_DEFAULT_MAX_INTERVAL_TICKS = 4800;
   private static final int RECENT_DEFAULT_MIN_INTERVAL_TICKS = 7200;
   private static final int RECENT_DEFAULT_MAX_INTERVAL_TICKS = 18000;
   private static final int PRIOR_DEFAULT_MIN_INTERVAL_TICKS = 14400;
   private static final int PRIOR_DEFAULT_MAX_INTERVAL_TICKS = 36000;

   public static final int DEFAULT_MIN_INTERVAL_TICKS = 6000;
   public static final int DEFAULT_MAX_INTERVAL_TICKS = 14400;

   private static final Builder BUILDER = new Builder();

   public static final IntValue CONFIG_SCHEMA_VERSION = BUILDER.comment(
         "Internal config schema version for one-time safe default migrations (do not lower)."
      )
      .defineInRange("configSchemaVersion", 1, 1, 100);

   public static final BooleanValue ENABLED = BUILDER.comment("Master switch for the phantom footstep effect.").define("enabled", true);

   public static final IntValue MIN_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Minimum ticks (20 ticks/second) between phantom footstep sequences for a given player.", "Default of 6000 is 5 minutes."}
      )
      .defineInRange("minIntervalTicks", DEFAULT_MIN_INTERVAL_TICKS, 20, Integer.MAX_VALUE);

   public static final IntValue MAX_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Maximum ticks (20 ticks/second) between phantom footstep sequences for a given player.", "Default of 14400 is 12 minutes."}
      )
      .defineInRange("maxIntervalTicks", DEFAULT_MAX_INTERVAL_TICKS, 20, Integer.MAX_VALUE);

   public static final DoubleValue MIN_RADIUS = BUILDER.comment("Minimum horizontal distance (in blocks) from the player the fake footstep can play at.")
      .defineInRange("minRadius", 3.0, 1.0, 64.0);

   public static final DoubleValue MAX_RADIUS = BUILDER.comment("Maximum horizontal distance (in blocks) from the player the fake footstep can play at.")
      .defineInRange("maxRadius", 8.0, 1.0, 64.0);

   public static final DoubleValue VOLUME = BUILDER.comment("Volume multiplier applied on top of the ground block's own step-sound volume.")
      .defineInRange("volume", 1.0, 0.0, 5.0);

   public static final BooleanValue STOP_WHEN_PLAYER_TURNS = BUILDER.comment(
         "If true, turning quickly toward active phantom footsteps cuts the remaining steps dead-silent."
      )
      .define("stopWhenPlayerTurns", true);

   public static final DoubleValue TURN_STOP_ANGLE_DEGREES = BUILDER.comment(
         "Minimum yaw turn in degrees toward the footstep source that immediately halts the sequence. Default 65.0."
      )
      .defineInRange("turnStopAngleDegrees", 65.0, 20.0, 175.0);

   public static final DoubleValue APPROACHING_CHANCE = BUILDER.comment(
         "Probability (0.0-1.0) that a footstep sequence walks directly toward the player's back before stopping abruptly."
      )
      .defineInRange("approachingChance", 0.35, 0.0, 1.0);

   public static final DoubleValue UPSTAIRS_CHANCE = BUILDER.comment(
         "Probability (0.0-1.0) of trying overhead attic/roof footsteps when a walkable upper floor exists 3-5 blocks above."
      )
      .defineInRange("upstairsChance", 0.25, 0.0, 1.0);

   public static final BooleanValue ONE_STEP_TOO_MANY = BUILDER.comment(
         new String[]{
            "If true, someone rarely walks along behind the player in the player's own rhythm and stops one step too late.",
            "Over several days it becomes two or three steps, and they come closer. Only that player hears them."
         }
      )
      .define("oneStepTooMany", true);

   public static final IntValue ONE_STEP_TOO_MANY_MIN_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Minimum ticks between two times someone walks along with a given player.", "Default of 24000 is one Minecraft day (20 minutes)."}
      )
      .defineInRange("oneStepTooManyMinIntervalTicks", 24000, 1200, Integer.MAX_VALUE);

   public static final IntValue ONE_STEP_TOO_MANY_MAX_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Maximum ticks between two times someone walks along with a given player.", "Default of 48000 is two Minecraft days (40 minutes)."}
      )
      .defineInRange("oneStepTooManyMaxIntervalTicks", 48000, 1200, Integer.MAX_VALUE);

   public static final BooleanValue FOOTPRINTS = BUILDER.comment(
         new String[]{
            "If true, whoever walked along leaves prints of bare feet in snow, sand and mud.",
            "They are only drawn, no block changes. Players without the mod on their side just hear the steps."
         }
      )
      .define("footprints", true);

   public static final IntValue FOOTPRINT_MINUTES = BUILDER.comment("Minutes until a footprint has faded away.")
      .defineInRange("footprintMinutes", 4, 1, 60);

   public static final ModConfigSpec SPEC = BUILDER.build();

   private PhantomStepsConfig() {
   }

   /**
    * Runs once per config file and upgrades only exact untouched defaults of older versions.
    * Whatever is set afterwards stays, even if it matches an old default.
    */
   public static boolean migrateLegacyFrequencyDefaults() {
      if (!SPEC.isLoaded() || CONFIG_SCHEMA_VERSION.get() >= 2) {
         return false;
      }
      CONFIG_SCHEMA_VERSION.set(2);
      int min = MIN_INTERVAL_TICKS.get();
      int max = MAX_INTERVAL_TICKS.get();
      boolean originalDefaults = min == LEGACY_DEFAULT_MIN_INTERVAL_TICKS && max == LEGACY_DEFAULT_MAX_INTERVAL_TICKS;
      boolean previousDefaults = min == PREVIOUS_DEFAULT_MIN_INTERVAL_TICKS && max == PREVIOUS_DEFAULT_MAX_INTERVAL_TICKS;
      boolean recentDefaults = min == RECENT_DEFAULT_MIN_INTERVAL_TICKS && max == RECENT_DEFAULT_MAX_INTERVAL_TICKS;
      boolean priorDefaults = min == PRIOR_DEFAULT_MIN_INTERVAL_TICKS && max == PRIOR_DEFAULT_MAX_INTERVAL_TICKS;
      if (originalDefaults || previousDefaults || recentDefaults || priorDefaults) {
         MIN_INTERVAL_TICKS.set(DEFAULT_MIN_INTERVAL_TICKS);
         MAX_INTERVAL_TICKS.set(DEFAULT_MAX_INTERVAL_TICKS);
      }
      try {
         SPEC.save();
      } catch (RuntimeException e) {
         // A write-protected file must not stop the game. The new values apply anyway.
         LogUtils.getLogger().warn("Could not save the updated defaults", e);
      }
      return originalDefaults || previousDefaults || recentDefaults || priorDefaults;
   }
}
