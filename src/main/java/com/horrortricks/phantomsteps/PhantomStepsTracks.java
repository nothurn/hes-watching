package com.horrortricks.phantomsteps;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/** The footprints this client was shown. Uses no client classes, so a dedicated server can load it too. */
public final class PhantomStepsTracks {
   private static final int MAX_TRACKS = 240;
   private static final List<Track> TRACKS = new ArrayList<>();

   private PhantomStepsTracks() {
   }

   static void receive(Level level, List<PhantomStepsFootprint> prints, int lifetimeTicks) {
      if (!PhantomStepsConfig.ENABLED.get() || !PhantomStepsConfig.FOOTPRINTS.get() || lifetimeTicks <= 0) {
         return;
      }
      for (PhantomStepsFootprint print : prints) {
         TRACKS.add(new Track(print, level.dimension(), level.getGameTime(), lifetimeTicks));
      }
      if (TRACKS.size() > MAX_TRACKS) {
         TRACKS.subList(0, TRACKS.size() - MAX_TRACKS).clear();
      }
   }

   /** Takes away what has faded and what has lost its ground. Prints in chunks that are not loaded right now are kept. */
   public static void removeVanished(Level level) {
      TRACKS.removeIf(
         track -> track.dimension().equals(level.dimension())
            && (track.strength(level.getGameTime()) <= 0.0F || track.print().isGroundLoaded(level) && !track.print().liesOnGround(level))
      );
   }

   public static List<Track> all() {
      return TRACKS;
   }

   public static void clear() {
      TRACKS.clear();
   }

   public record Track(PhantomStepsFootprint print, ResourceKey<Level> dimension, long madeAt, int lifetimeTicks) {
      /** 1 while fresh, then slowly down to 0 during the last third of its time. */
      public float strength(long gameTime) {
         float left = 1.0F - (float) (gameTime - this.madeAt) / this.lifetimeTicks;
         return Math.clamp(left * 3.0F, 0.0F, 1.0F);
      }
   }
}
