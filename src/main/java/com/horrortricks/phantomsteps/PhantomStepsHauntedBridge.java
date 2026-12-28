package com.horrortricks.phantomsteps;

import java.lang.reflect.Method;
import net.neoforged.fml.ModList;

final class PhantomStepsHauntedBridge {
   private static volatile boolean initialized = false;
   private static Method isMasterEnabledMethod;
   private static Method getGlobalIntensityMethod;
   private static Method scaleIntervalTicksMethod;

   private PhantomStepsHauntedBridge() {
   }

   private static void ensureInit() {
      if (initialized) {
         return;
      }
      initialized = true;
      if (!ModList.get().isLoaded("hauntedcore")) {
         return;
      }
      try {
         Class<?> cfg = Class.forName("com.horrortricks.hauntedcore.HauntedCoreConfig");
         isMasterEnabledMethod = cfg.getMethod("isMasterEnabled");
         getGlobalIntensityMethod = cfg.getMethod("getGlobalIntensity");
         scaleIntervalTicksMethod = cfg.getMethod("scaleIntervalTicks", int.class);
      } catch (ReflectiveOperationException ignored) {
         isMasterEnabledMethod = null;
         getGlobalIntensityMethod = null;
         scaleIntervalTicksMethod = null;
      }
   }

   static boolean isAutoTriggerAllowed() {
      ensureInit();
      if (isMasterEnabledMethod == null || getGlobalIntensityMethod == null) {
         return true;
      }
      try {
         boolean enabled = (Boolean) isMasterEnabledMethod.invoke(null);
         double intensity = (Double) getGlobalIntensityMethod.invoke(null);
         return enabled && intensity > 0.0;
      } catch (ReflectiveOperationException ignored) {
         return true;
      }
   }

   static int scaleIntervalTicks(int baseTicks) {
      ensureInit();
      if (scaleIntervalTicksMethod == null) {
         return Math.max(20, baseTicks);
      }
      try {
         return (Integer) scaleIntervalTicksMethod.invoke(null, baseTicks);
      } catch (ReflectiveOperationException ignored) {
         return Math.max(20, baseTicks);
      }
   }
}
