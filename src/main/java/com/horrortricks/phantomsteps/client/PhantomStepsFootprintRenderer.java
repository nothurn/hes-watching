package com.horrortricks.phantomsteps.client;

import com.horrortricks.phantomsteps.PhantomStepsFootprint;
import com.horrortricks.phantomsteps.PhantomStepsMod;
import com.horrortricks.phantomsteps.PhantomStepsTracks;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Draws the footprints flat on the ground, one texture pixel as large as a pixel of the block below. */
final class PhantomStepsFootprintRenderer {
   private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
      PhantomStepsMod.MOD_ID, "textures/misc/bare_footprint.png"
   );
   private static final double MAX_DISTANCE_SQR = 64.0 * 64.0;
   private static final int SNOW_SHADE = 0x7A92B4;
   private static final int MUD_SHADE = 0x141115;

   private PhantomStepsFootprintRenderer() {
   }

   static void render(RenderLevelStageEvent event) {
      ClientLevel level = Minecraft.getInstance().level;
      if (level == null) {
         return;
      }
      Vec3 camera = event.getCamera().getPosition();
      PoseStack.Pose pose = event.getPoseStack().last();
      MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
      VertexConsumer consumer = null;
      for (PhantomStepsTracks.Track track : PhantomStepsTracks.all()) {
         PhantomStepsFootprint print = track.print();
         float strength = track.strength(level.getGameTime());
         Vec3 middle = new Vec3(print.x(), print.y(), print.z());
         if (strength <= 0.0F
            || !track.dimension().equals(level.dimension())
            || middle.distanceToSqr(camera) > MAX_DISTANCE_SQR
            || !event.getFrustum().isVisible(AABB.ofSize(middle, 1.0, 0.1, 1.0))) {
            continue;
         }
         if (consumer == null) {
            consumer = buffers.getBuffer(PrintRenderType.PRINT);
         }
         draw(level, print, strength, camera, pose, consumer);
      }
      if (consumer != null) {
         buffers.endBatch(PrintRenderType.PRINT);
      }
   }

   private static void draw(
      ClientLevel level, PhantomStepsFootprint print, float strength, Vec3 camera, PoseStack.Pose pose, VertexConsumer consumer
   ) {
      int shade = shadeOf(level, print.ground());
      int color = Math.round(strength * 255.0F) << 24 | shade;
      int light = LevelRenderer.getLightColor(level, BlockPos.containing(print.x(), print.y() + 0.3, print.z()));
      for (int corner = 0; corner < 4; corner++) {
         // The texture covers one whole block, the foot sits in its middle.
         Vec3 point = print.corner(corner, 0.5, 0.5).subtract(camera);
         boolean right = corner >= 2;
         consumer.addVertex(pose, (float) point.x, (float) point.y + 0.002F, (float) point.z)
            .setColor(color)
            .setUv(right == print.left() ? 1.0F : 0.0F, corner == 0 || corner == 3 ? 0.0F : 1.0F)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, 0.0F, 1.0F, 0.0F);
      }
   }

   /** The colour of the ground where it is pressed in and lies in shadow. */
   private static int shadeOf(ClientLevel level, BlockPos pos) {
      BlockState ground = level.getBlockState(pos);
      if (ground.is(BlockTags.SNOW)) {
         return SNOW_SHADE;
      }
      if (ground.is(Blocks.MUD)) {
         return MUD_SHADE;
      }
      int color = ground.getMapColor(level, pos).col;
      int red = (int) ((color >> 16 & 255) * 0.55F);
      int green = (int) ((color >> 8 & 255) * 0.45F);
      int blue = (int) ((color & 255) * 0.38F);
      return red << 16 | green << 8 | blue;
   }

   /** Like the shadow below entities, but lit like the ground it lies on. */
   private static final class PrintRenderType extends RenderType {
      private static final RenderType PRINT = create(
         "phantomsteps_footprint",
         DefaultVertexFormat.NEW_ENTITY,
         VertexFormat.Mode.QUADS,
         1536,
         false,
         true,
         RenderType.CompositeState.builder()
            .setShaderState(RENDERTYPE_ENTITY_TRANSLUCENT_CULL_SHADER)
            .setTextureState(new TextureStateShard(TEXTURE, false, false))
            .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
            .setLightmapState(LIGHTMAP)
            .setOverlayState(OVERLAY)
            .setWriteMaskState(COLOR_WRITE)
            .setLayeringState(VIEW_OFFSET_Z_LAYERING)
            .createCompositeState(false)
      );

      private PrintRenderType() {
         super("phantomsteps_footprint", DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS, 1536, false, true, () -> {
         }, () -> {
         });
      }
   }
}
