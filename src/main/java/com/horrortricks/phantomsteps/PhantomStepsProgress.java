package com.horrortricks.phantomsteps;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.saveddata.SavedData;

/** How far it has come for each player, saved with the world: on how many days someone walked along, and when it may happen again. */
final class PhantomStepsProgress extends SavedData {
   static final long DAY_TICKS = 24000L;
   private static final String FILE_ID = "phantomsteps_followers";
   private final Map<UUID, Entry> players = new HashMap<>();

   static PhantomStepsProgress get(MinecraftServer server) {
      return server.overworld().getDataStorage().computeIfAbsent(new Factory<>(PhantomStepsProgress::new, PhantomStepsProgress::load), FILE_ID);
   }

   /** The first call for a player only sets the first date. A date further away than the longest interval is set anew. */
   boolean isDue(UUID id, long gameTime, RandomSource random) {
      Entry entry = this.players.computeIfAbsent(id, unused -> new Entry());
      if (entry.nextTime == 0L || entry.nextTime - gameTime > maxInterval()) {
         this.scheduleNext(id, gameTime, random);
         return false;
      }
      return gameTime >= entry.nextTime;
   }

   int days(UUID id) {
      Entry entry = this.players.get(id);
      return entry == null ? 0 : entry.days;
   }

   long nextTime(UUID id) {
      Entry entry = this.players.get(id);
      return entry == null ? 0L : entry.nextTime;
   }

   /** Counts at most once per Minecraft day, so it can only grow over several days. */
   void completed(UUID id, long gameTime, RandomSource random) {
      Entry entry = this.players.computeIfAbsent(id, unused -> new Entry());
      long day = gameTime / DAY_TICKS;
      if (entry.lastDay != day) {
         entry.lastDay = day;
         entry.days++;
      }
      this.scheduleNext(id, gameTime, random);
   }

   void scheduleNext(UUID id, long gameTime, RandomSource random) {
      int min = PhantomStepsHauntedBridge.scaleIntervalTicks(PhantomStepsConfig.ONE_STEP_TOO_MANY_MIN_INTERVAL_TICKS.get());
      int max = maxInterval();
      this.setNextTime(id, gameTime + PhantomStepsEvents.randomInclusive(random, Math.min(min, max), Math.max(min, max)));
   }

   void setNextTime(UUID id, long nextTime) {
      this.players.computeIfAbsent(id, unused -> new Entry()).nextTime = nextTime;
      this.setDirty();
   }

   private static int maxInterval() {
      return PhantomStepsHauntedBridge.scaleIntervalTicks(
         Math.max(PhantomStepsConfig.ONE_STEP_TOO_MANY_MIN_INTERVAL_TICKS.get(), PhantomStepsConfig.ONE_STEP_TOO_MANY_MAX_INTERVAL_TICKS.get())
      );
   }

   static PhantomStepsProgress load(CompoundTag tag, HolderLookup.Provider registries) {
      PhantomStepsProgress progress = new PhantomStepsProgress();
      for (Tag element : tag.getList("players", Tag.TAG_COMPOUND)) {
         CompoundTag saved = (CompoundTag) element;
         if (saved.hasUUID("id")) {
            Entry entry = new Entry();
            entry.days = saved.getInt("days");
            entry.lastDay = saved.getLong("lastDay");
            entry.nextTime = saved.getLong("nextTime");
            progress.players.put(saved.getUUID("id"), entry);
         }
      }
      return progress;
   }

   @Override
   public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
      ListTag list = new ListTag();
      this.players.forEach((id, entry) -> {
         CompoundTag saved = new CompoundTag();
         saved.putUUID("id", id);
         saved.putInt("days", entry.days);
         saved.putLong("lastDay", entry.lastDay);
         saved.putLong("nextTime", entry.nextTime);
         list.add(saved);
      });
      tag.put("players", list);
      return tag;
   }

   private static final class Entry {
      private int days;
      private long lastDay = -1L;
      private long nextTime;
   }
}
