package com.horrortricks.phantomsteps;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.Test;

class PhantomStepsCoreTest {
   @Test
   void defaultsAreBalancedAndAudible() {
      assertEquals(6000, PhantomStepsConfig.DEFAULT_MIN_INTERVAL_TICKS);
      assertEquals(14400, PhantomStepsConfig.DEFAULT_MAX_INTERVAL_TICKS);
      assertEquals(0.55F, PhantomStepsEvents.STEP_VOLUME_SCALE, 1.0E-6F);
   }

   @Test
   void failedWalkUsesShortRetryInsteadOfLongCooldown() {
      RandomSource random = RandomSource.create(999L);
      for (int i = 0; i < 200; i++) {
         int retryDelay = PhantomStepsEvents.computeNextDelayTicks(
            false,
            PhantomStepsConfig.DEFAULT_MIN_INTERVAL_TICKS,
            PhantomStepsConfig.DEFAULT_MAX_INTERVAL_TICKS,
            random
         );
         assertTrue(
            retryDelay >= PhantomStepsEvents.SHORT_RETRY_MIN_TICKS && retryDelay <= PhantomStepsEvents.SHORT_RETRY_MAX_TICKS,
            "Unexpected failed-walk retry delay: " + retryDelay
         );
      }
   }

   @Test
   void successfulWalkUsesUniformRangeWithoutMaxSkew() {
      RandomSource random = RandomSource.create(2026L);
      int samples = 2000;
      long sum = 0L;
      for (int i = 0; i < samples; i++) {
         int delay = PhantomStepsEvents.computeNextDelayTicks(
            true,
            PhantomStepsConfig.DEFAULT_MIN_INTERVAL_TICKS,
            PhantomStepsConfig.DEFAULT_MAX_INTERVAL_TICKS,
            random
         );
         assertTrue(delay >= 6000 && delay <= 14400, "Delay out of bounds: " + delay);
         sum += delay;
      }
      double avg = (double) sum / samples;
      // Uniform mean of [6000, 14400] is 10200 (old Math.max(r1, r2) mean was ~11600)
      assertTrue(avg > 9800.0 && avg < 10600.0, "Expected uniform mean near 10200, got: " + avg);
   }

   @Test
   void stopOnTurnTriggersOnlyWhenTurningTowardStepSource() {
      // Player faces South (yaw 0 -> look +Z); steps are behind them at North (0, -6)
      assertFalse(PhantomStepsEvents.shouldStopOnTurn(0.0F, 15.0F, 0.0, 0.0, 0.0, -6.0, 65.0));
      // Turning 180 deg to face North (yaw 180) directly toward steps -> MUST stop!
      assertTrue(PhantomStepsEvents.shouldStopOnTurn(0.0F, 180.0F, 0.0, 0.0, 0.0, -6.0, 65.0));
      // Turning 90 deg East (yaw -90 -> look +X) perpendicular to steps at (0, -6) -> does not face steps
      assertFalse(PhantomStepsEvents.shouldStopOnTurn(0.0F, -90.0F, 0.0, 0.0, 0.0, -6.0, 65.0));
   }
}
