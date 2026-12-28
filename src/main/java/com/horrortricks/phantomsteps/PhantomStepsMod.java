package com.horrortricks.phantomsteps;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig.Type;
import net.neoforged.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

@Mod("phantomsteps")
public class PhantomStepsMod {
   public static final String MOD_ID = "phantomsteps";
   private static final Logger LOGGER = LogUtils.getLogger();

   public PhantomStepsMod(IEventBus modEventBus, ModContainer modContainer) {
      modEventBus.addListener(PhantomStepsMod::onConfigLoad);
      modEventBus.addListener(PhantomStepsNetworking::onRegisterPayloadHandlers);
      modContainer.registerConfig(Type.COMMON, PhantomStepsConfig.SPEC);
      LOGGER.info("Phantom Steps initialized.");
   }

   private static void onConfigLoad(ModConfigEvent.Loading event) {
      if (event.getConfig().getSpec() == PhantomStepsConfig.SPEC) {
         PhantomStepsConfig.migrateLegacyFrequencyDefaults();
      }
   }
}
