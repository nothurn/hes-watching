package com.horrortricks.phantomsteps;

import static org.junit.jupiter.api.Assertions.*;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class PhantomStepsFollowTest {
   @Test
   void oneStepBecomesTwoAndThreeOverDays() {
      RandomSource random = RandomSource.create(5L);
      boolean[] seen = new boolean[4];
      for (int i = 0; i < 200; i++) {
         assertEquals(1, PhantomStepsFollow.extraSteps(0, random));
         assertEquals(1, PhantomStepsFollow.extraSteps(1, random));
         assertEquals(2, PhantomStepsFollow.extraSteps(2, random));
         assertEquals(2, PhantomStepsFollow.extraSteps(3, random));
         seen[PhantomStepsFollow.extraSteps(4 + i, random)] = true;
      }
      assertArrayEquals(new boolean[]{false, false, true, true}, seen);
   }

   @Test
   void configOfTheOldVersionKeepsItsValues() {
      CommentedConfig old = new TomlParser().parse(
         "configSchemaVersion = 2\nenabled = true\nminIntervalTicks = 7777\nmaxIntervalTicks = 8888\nminRadius = 4.0\nmaxRadius = 9.0\nvolume = 0.5\n"
            + "stopWhenPlayerTurns = false\nturnStopAngleDegrees = 50.0\napproachingChance = 0.1\nupstairsChance = 0.2\n"
      );
      PhantomStepsConfig.SPEC.correct(old);
      assertTrue(PhantomStepsConfig.SPEC.isCorrect(old));
      assertEquals(7777, old.getInt("minIntervalTicks"));
      assertEquals(8888, old.getInt("maxIntervalTicks"));
      assertEquals(0.5, old.<Double>get("volume"));
      assertEquals(false, old.get("stopWhenPlayerTurns"));
      assertEquals(true, old.get("oneStepTooMany"));
      assertEquals(true, old.get("footprints"));
      assertEquals(4, old.getInt("footprintMinutes"));
   }

   @Test
   void printLiesFlatWithToesInWalkingDirection() {
      for (int direction = 0; direction < 16; direction++) {
         PhantomStepsFootprint print = new PhantomStepsFootprint(10.0, 64.0, -20.0, (byte) direction, true);
         Vec3 frontLeft = print.corner(0, 0.5, 0.25);
         Vec3 backLeft = print.corner(1, 0.5, 0.25);
         Vec3 backRight = print.corner(2, 0.5, 0.25);
         Vec3 frontRight = print.corner(3, 0.5, 0.25);
         // Seen from above, otherwise the game would not draw it.
         assertTrue(backLeft.subtract(frontLeft).cross(backRight.subtract(backLeft)).y > 0.0);
         assertEquals(1.0, frontLeft.distanceTo(backLeft), 1.0E-9);
         assertEquals(0.5, frontLeft.distanceTo(frontRight), 1.0E-9);
         Vec3 toes = frontLeft.add(frontRight).subtract(backLeft).subtract(backRight).normalize();
         assertEquals(0.0, toes.distanceTo(Vec3.directionFromRotation(0.0F, direction * 22.5F)), 1.0E-3);
      }
   }

   @Test
   void printSurvivesTheNetwork() {
      ByteBuf buffer = Unpooled.buffer();
      PhantomStepsFootprint print = new PhantomStepsFootprint(-12.25, 63.875, 30000000.5, (byte) 13, false);
      PhantomStepsFootprint.STREAM_CODEC.encode(buffer, print);
      assertEquals(print, PhantomStepsFootprint.STREAM_CODEC.decode(buffer));
      assertEquals(0, buffer.readableBytes());
   }

   @Test
   void bothLanguagesHaveTheSameTexts() throws Exception {
      JsonObject english = language("en_us");
      JsonObject german = language("de_de");
      assertEquals(english.keySet(), german.keySet());
      for (String key : english.keySet()) {
         assertEquals(english.get(key).getAsString().contains("%s"), german.get(key).getAsString().contains("%s"), key);
      }
   }

   @Test
   void drawnFootIsAsLargeAsTheGroundItNeeds() throws Exception {
      BufferedImage image;
      try (InputStream in = PhantomStepsMod.class.getResourceAsStream("/assets/phantomsteps/textures/misc/bare_footprint.png")) {
         image = ImageIO.read(in);
      }
      assertEquals(16, image.getWidth());
      assertEquals(16, image.getHeight());
      int halfLength = (int) (PhantomStepsFootprint.HALF_LENGTH * 16.0);
      int halfWidth = (int) (PhantomStepsFootprint.HALF_WIDTH * 16.0);
      int pixelsAtTheSides = 0;
      for (int x = 0; x < 16; x++) {
         for (int y = 0; y < 16; y++) {
            boolean drawn = image.getRGB(x, y) >>> 24 != 0;
            boolean inside = x >= 8 - halfWidth && x < 8 + halfWidth && y >= 8 - halfLength && y < 8 + halfLength;
            assertTrue(inside || !drawn, "pixel outside of the foot: " + x + ", " + y);
            pixelsAtTheSides += drawn && (x == 8 - halfWidth || x == 7 + halfWidth || y == 8 - halfLength || y == 7 + halfLength) ? 1 : 0;
         }
      }
      assertTrue(pixelsAtTheSides >= 4, "the foot is smaller than its ground");
   }

   private static JsonObject language(String name) throws Exception {
      try (InputStream in = PhantomStepsMod.class.getResourceAsStream("/assets/phantomsteps/lang/" + name + ".json")) {
         return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
      }
   }
}
