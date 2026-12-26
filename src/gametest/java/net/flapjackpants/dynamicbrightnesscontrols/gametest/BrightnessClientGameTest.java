package net.flapjackpants.dynamicbrightnesscontrols.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.flapjackpants.dynamicbrightnesscontrols.config.ModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

/** Stands the player on full and partial-height blocks at noon, in the open and in a sealed room. */
public class BrightnessClientGameTest implements FabricClientGameTest {
	private static final BlockPos FLOOR = new BlockPos(0, 100, 0);
	private static final List<String> FULL_BLOCKS = List.of("stone");
	private static final List<String> PARTIAL_BLOCKS = List.of(
			"soul_sand", "mud", "dirt_path", "farmland[moisture=7]", "stone_slab", "chest");

	@Override
	public void runTest(ClientGameTestContext context) {
		ModConfig config = new ModConfig();
		List<String> failures = new ArrayList<>();

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			world.getServer().runCommand("time set noon");
			for (String block : FULL_BLOCKS) {
				check(context, world, block, false, false, config.overworldGamma, failures);
				check(context, world, block, false, true, config.caveGamma, failures);
			}
			for (String block : PARTIAL_BLOCKS) {
				check(context, world, block, true, false, config.overworldGamma, failures);
				check(context, world, block, true, true, config.caveGamma, failures);
			}
		}

		if (!failures.isEmpty()) throw new AssertionError(String.join("\n", failures));
	}

	private static void check(ClientGameTestContext context, TestSingleplayerContext world, String block,
			boolean partial, boolean cave, double expected, List<String> failures) {
		String name = block + (cave ? " in cave" : " under open sky");
		world.getServer().runCommand("fill -4 99 -4 4 106 4 air");
		world.getServer().runCommand(cave ? "fill -4 99 -4 4 106 4 stone hollow" : "fill -4 99 -4 4 99 4 stone");
		world.getServer().runCommand("setblock 0 100 0 " + block);
		world.getServer().runCommand("tp @a 0.5 101.1 0.5");
		// Long enough to land, relight, and finish the gamma transition.
		context.waitTicks(120);

		context.runOnClient(client -> {
			BlockPos feet = client.player.blockPosition();
			if (!client.player.onGround() || !feet.equals(partial ? FLOOR : FLOOR.above())) {
				throw new AssertionError(name + ": player is not standing on the block, feet at " + client.player.position());
			}
			double gamma = client.options.gamma().get();
			System.out.printf(Locale.ROOT, "Daylite test: %s: feet sky light %d, eye sky light %d, gamma %.4f%n", name,
					client.level.getBrightness(LightLayer.SKY, feet),
					client.level.getBrightness(LightLayer.SKY, BlockPos.containing(client.player.getEyePosition())), gamma);
			if (Math.abs(gamma - expected) > 0.01) {
				failures.add(name + ": expected gamma " + expected + " but was " + gamma);
			}
		});
		context.takeScreenshot("daylite " + name.replaceAll("[^a-z_ ]", ""));
	}
}
