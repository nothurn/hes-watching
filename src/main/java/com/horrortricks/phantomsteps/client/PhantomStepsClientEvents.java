package com.horrortricks.phantomsteps.client;

import com.horrortricks.phantomsteps.PhantomStepsMod;
import com.horrortricks.phantomsteps.PhantomStepsTracks;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut;
import net.neoforged.neoforge.client.event.ClientTickEvent.Post;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = PhantomStepsMod.MOD_ID, value = Dist.CLIENT)
public final class PhantomStepsClientEvents {
   private static final int GROUND_CHECK_TICKS = 4;

   private PhantomStepsClientEvents() {
   }

   @SubscribeEvent
   public static void onClientTick(Post event) {
      Minecraft minecraft = Minecraft.getInstance();
      if (minecraft.level != null && !minecraft.isPaused() && minecraft.level.getGameTime() % GROUND_CHECK_TICKS == 0L) {
         PhantomStepsTracks.removeVanished(minecraft.level);
      }
   }

   @SubscribeEvent
   public static void onLoggingOut(LoggingOut event) {
      PhantomStepsTracks.clear();
   }

   @SubscribeEvent
   public static void onRenderLevel(RenderLevelStageEvent event) {
      if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES && !PhantomStepsTracks.all().isEmpty()) {
         PhantomStepsFootprintRenderer.render(event);
      }
   }
}
