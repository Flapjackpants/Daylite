package net.flapjackpants.dynamicbrightnesscontrols.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.flapjackpants.dynamicbrightnesscontrols.DynamicBrightnessControlsModMenu;
import net.flapjackpants.dynamicbrightnesscontrols.config.ModConfig;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LightLayer;

/**
 * Stands the player on full and partial-height blocks at noon, in the open and in a sealed room,
 * then checks night, the Nether, the End, and turning the mod off in the config screen.
 */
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

			// Distinct values, so that one environment cannot pass with another one's gamma.
			ModConfig.get().nightGamma = 0.8;
			ModConfig.get().netherGamma = 0.4;
			ModConfig.get().endGamma = 0.6;
			world.getServer().runCommand("time set midnight");
			check(context, world, "stone", false, false, 0.8, failures);
			// Spectators do not fall into the lava or the void.
			world.getServer().runCommand("gamemode spectator @a");
			world.getServer().runCommand("execute in the_nether run tp @a 0.5 101.1 0.5");
			context.waitTicks(120);
			expectGamma(context, "nether", 0.4, failures);
			world.getServer().runCommand("execute in the_end run tp @a 0.5 101.1 0.5");
			context.waitTicks(120);
			expectGamma(context, "end", 0.6, failures);
			world.getServer().runCommand("execute in overworld run tp @a 0.5 101.1 0.5");
			world.getServer().runCommand("gamemode survival @a");
			world.getServer().runCommand("time set noon");
			context.waitTicks(120);
			expectGamma(context, "back in overworld", config.overworldGamma, failures);

			disableInConfigScreen(context);
			check(context, world, "stone", false, true, config.overworldGamma, failures);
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
			System.out.printf(Locale.ROOT, "Daylite test: %s: feet sky light %d, eye sky light %d%n", name,
					client.level.getBrightness(LightLayer.SKY, feet),
					client.level.getBrightness(LightLayer.SKY, BlockPos.containing(client.player.getEyePosition())));
		});
		expectGamma(context, name, expected, failures);
	}

	private static void expectGamma(ClientGameTestContext context, String name, double expected, List<String> failures) {
		double gamma = context.computeOnClient(client -> client.options.gamma().get());
		System.out.printf(Locale.ROOT, "Daylite test: %s: gamma %.4f%n", name, gamma);
		if (Math.abs(gamma - expected) > 0.01) {
			failures.add(name + ": expected gamma " + expected + " but was " + gamma);
		}
		context.takeScreenshot("daylite " + name.replaceAll("[^a-z_ ]", ""));
	}

	private static void disableInConfigScreen(ClientGameTestContext context) {
		context.setScreen(() -> new DynamicBrightnessControlsModMenu().getModConfigScreenFactory().create(null));
		context.waitTicks(5);
		context.takeScreenshot("daylite config screen");
		double[] toggle = context.computeOnClient(client -> {
			AbstractButton button = findButton(client.gui.screen(), "Yes");
			double scale = client.getWindow().getGuiScale();
			return new double[] {(button.getX() + button.getWidth() / 2.0) * scale, (button.getY() + button.getHeight() / 2.0) * scale};
		});
		context.getInput().setCursorPos(toggle[0], toggle[1]);
		context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
		context.waitTicks(5);
		context.takeScreenshot("daylite config screen edited");
		context.clickScreenButton("text.cloth-config.save_and_done");
		context.waitFor(client -> client.gui.screen() == null);

		ModConfig.load();
		if (ModConfig.get().modEnabled) throw new AssertionError("Turning the mod off in the config screen was not saved");
	}

	/** Matches the end of the label, because Cloth Config puts a color code in front of it. */
	private static AbstractButton findButton(ContainerEventHandler parent, String text) {
		for (GuiEventListener child : parent.children()) {
			if (child instanceof AbstractButton button && button.getMessage().getString().endsWith(text)) return button;
			if (child instanceof ContainerEventHandler container) {
				AbstractButton button = findButton(container, text);
				if (button != null) return button;
			}
		}
		return null;
	}
}
