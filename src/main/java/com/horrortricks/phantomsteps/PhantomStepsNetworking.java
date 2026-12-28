package com.horrortricks.phantomsteps;

import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

final class PhantomStepsNetworking {
   private static final int MAX_PRINTS_PER_PACKET = 64;

   private PhantomStepsNetworking() {
   }

   /** Optional on both sides: players without the mod can still join and simply see no footprints. */
   static void onRegisterPayloadHandlers(RegisterPayloadHandlersEvent event) {
      event.registrar("1").optional().playToClient(FootprintsPayload.TYPE, FootprintsPayload.STREAM_CODEC, PhantomStepsNetworking::handleFootprints);
   }

   private static void handleFootprints(FootprintsPayload payload, IPayloadContext context) {
      context.enqueueWork(() -> PhantomStepsTracks.receive(context.player().level(), payload.prints(), payload.lifetimeTicks()));
   }

   static boolean canSeeFootprints(ServerPlayer player) {
      return PhantomStepsConfig.FOOTPRINTS.get() && player.connection.hasChannel(FootprintsPayload.TYPE);
   }

   static void sendFootprints(ServerPlayer player, List<PhantomStepsFootprint> prints) {
      int lifetimeTicks = PhantomStepsConfig.FOOTPRINT_MINUTES.get() * 1200;
      for (int from = 0; from < prints.size(); from += MAX_PRINTS_PER_PACKET) {
         List<PhantomStepsFootprint> part = List.copyOf(prints.subList(from, Math.min(prints.size(), from + MAX_PRINTS_PER_PACKET)));
         PacketDistributor.sendToPlayer(player, new FootprintsPayload(part, lifetimeTicks));
      }
   }

   record FootprintsPayload(List<PhantomStepsFootprint> prints, int lifetimeTicks) implements CustomPacketPayload {
      static final Type<FootprintsPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(PhantomStepsMod.MOD_ID, "footprints"));
      static final StreamCodec<RegistryFriendlyByteBuf, FootprintsPayload> STREAM_CODEC = StreamCodec.composite(
         PhantomStepsFootprint.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_PRINTS_PER_PACKET)),
         FootprintsPayload::prints,
         ByteBufCodecs.VAR_INT,
         FootprintsPayload::lifetimeTicks,
         FootprintsPayload::new
      );

      @Override
      public Type<FootprintsPayload> type() {
         return TYPE;
      }
   }
}
