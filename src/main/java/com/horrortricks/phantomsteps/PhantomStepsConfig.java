package com.horrortricks.phantomsteps;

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
   public static final int DEFAULT_MIN_INTERVAL_TICKS = 14400;
   public static final int DEFAULT_MAX_INTERVAL_TICKS = 36000;
   private static final Builder BUILDER = new Builder();
   public static final BooleanValue ENABLED = BUILDER.comment("Master switch for the phantom footstep effect.").define("enabled", true);
   public static final IntValue MIN_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Minimum ticks (20 ticks/second) between phantom footstep sequences for a given player.", "Default of 14400 is 12 minutes."}
      )
      .defineInRange("minIntervalTicks", DEFAULT_MIN_INTERVAL_TICKS, 20, Integer.MAX_VALUE);
   public static final IntValue MAX_INTERVAL_TICKS = BUILDER.comment(
         new String[]{"Maximum ticks (20 ticks/second) between phantom footstep sequences for a given player.", "Default of 36000 is 30 minutes; random scheduling is biased toward longer gaps."}
      )
      .defineInRange("maxIntervalTicks", DEFAULT_MAX_INTERVAL_TICKS, 20, Integer.MAX_VALUE);
   public static final DoubleValue MIN_RADIUS = BUILDER.comment("Minimum horizontal distance (in blocks) from the player the fake footstep can play at.")
      .defineInRange("minRadius", 3.0, 1.0, 64.0);
   public static final DoubleValue MAX_RADIUS = BUILDER.comment("Maximum horizontal distance (in blocks) from the player the fake footstep can play at.")
      .defineInRange("maxRadius", 8.0, 1.0, 64.0);
   public static final DoubleValue VOLUME = BUILDER.comment("Volume multiplier applied on top of the ground block's own step-sound volume.")
      .defineInRange("volume", 1.0, 0.0, 5.0);
   public static final ModConfigSpec SPEC = BUILDER.build();

   private PhantomStepsConfig() {
   }

   /**
    * Upgrades only exact defaults shipped by previous builds. A server owner
    * who changed either value to anything else is never overwritten.
    */
   public static boolean migrateLegacyFrequencyDefaults() {
      int min = MIN_INTERVAL_TICKS.get();
      int max = MAX_INTERVAL_TICKS.get();
      boolean originalDefaults = min == LEGACY_DEFAULT_MIN_INTERVAL_TICKS && max == LEGACY_DEFAULT_MAX_INTERVAL_TICKS;
      boolean previousDefaults = min == PREVIOUS_DEFAULT_MIN_INTERVAL_TICKS && max == PREVIOUS_DEFAULT_MAX_INTERVAL_TICKS;
      boolean recentDefaults = min == RECENT_DEFAULT_MIN_INTERVAL_TICKS && max == RECENT_DEFAULT_MAX_INTERVAL_TICKS;
      if (originalDefaults || previousDefaults || recentDefaults) {
         MIN_INTERVAL_TICKS.set(DEFAULT_MIN_INTERVAL_TICKS);
         MAX_INTERVAL_TICKS.set(DEFAULT_MAX_INTERVAL_TICKS);
         SPEC.save();
         return true;
      }

      return false;
   }

   static {
      BUILDER.push("general");
      BUILDER.pop();
   }
}
