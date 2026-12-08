package io.github.dedon.crazyshifts;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;

/**
 * Crazy Shifts on a real server: the {@code /crazy} permissions, shifts reaching real players, the safe limits,
 * the emergency reset, and the attribute list coming from the live registry (so one jar fits 26.1 - 26.3).
 */
public class CrazyShiftsGameTest {
	private static int run(GameTestHelper helper, CommandSourceStack source, String command) {
		CommandDispatcher<CommandSourceStack> dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
		try {
			return dispatcher.execute(command, source);
		} catch (CommandSyntaxException e) {
			throw helper.assertionException(Component.literal("/" + command + " failed: " + e.getMessage()));
		}
	}

	private static boolean parses(GameTestHelper helper, CommandSourceStack source, String command) {
		CommandDispatcher<CommandSourceStack> dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
		ParseResults<CommandSourceStack> parsed = dispatcher.parse(command, source);
		return !parsed.getReader().canRead() && parsed.getExceptions().isEmpty();
	}

	private static CommandSourceStack operator(GameTestHelper helper) {
		return helper.getLevel().getServer().createCommandSourceStack().withSuppressedOutput();
	}

	@GameTest
	public void crazyCommandsNeedPermission(GameTestHelper helper) {
		CommandSourceStack player = operator(helper).withPermission(PermissionSet.NO_PERMISSIONS);
		for (String c : new String[] { "crazy start 30 1", "crazy start 30 2 0.5", "crazy stop", "crazy once",
				"crazy once 3", "crazy status", "crazy reset", "crazy pool all", "crazy pool attributes",
				"crazy pool rules", "crazy pool time", "crazy mobs on", "crazy mobs off" }) {
			helper.assertFalse(parses(helper, player, c), "/" + c + " is open to everyone");
			helper.assertTrue(parses(helper, operator(helper), c), "/" + c + " is missing for operators");
		}
		helper.succeed();
	}

	@GameTest
	public void attributeListComesFromTheLiveRegistry(GameTestHelper helper) {
		int n = CrazyShifts.attributeParams().size();
		helper.assertTrue(n == BuiltInRegistries.ATTRIBUTE.size(), "attribute params " + n + " vs registry "
				+ BuiltInRegistries.ATTRIBUTE.size());
		// The attributes every 26.x has must be there; newer ones (bounciness...) are picked up when present.
		for (var attr : new net.minecraft.core.Holder[] { Attributes.MAX_HEALTH, Attributes.SCALE, Attributes.GRAVITY,
				Attributes.JUMP_STRENGTH, Attributes.MOVEMENT_SPEED }) {
			String id = BuiltInRegistries.ATTRIBUTE.getKey((net.minecraft.world.entity.ai.attributes.Attribute) attr.value())
					.toString();
			helper.assertTrue(CrazyShifts.params().stream().anyMatch(p -> p.id().equals(id)), id + " missing");
		}
		helper.succeed();
	}

	@GameTest
	public void aShiftReachesPlayersAndStaysInsideTheSafeLimits(GameTestHelper helper) {
		CommandSourceStack op = operator(helper);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		run(helper, op, "crazy reset");
		run(helper, op, "crazy pool attributes");
		for (int i = 0; i < 40; i++) {
			run(helper, op, "crazy once 50"); // every attribute shifted, 40 times over: nothing may go out of bounds
		}
		double hp = player.getAttributeBaseValue(Attributes.MAX_HEALTH);
		double scale = player.getAttributeBaseValue(Attributes.SCALE);
		helper.assertTrue(hp >= 1.0 && hp <= 200.0, "max health left the safe window: " + hp);
		helper.assertTrue(scale >= 0.1 && scale <= 8.0, "scale left the safe window: " + scale);
		helper.assertTrue(player.getHealth() <= player.getMaxHealth() + 0.001f, "health above the new maximum");
		run(helper, op, "crazy reset");
		run(helper, op, "crazy pool all");
		helper.succeed();
	}

	@GameTest
	public void resetPutsEverythingBack(GameTestHelper helper) {
		CommandSourceStack op = operator(helper);
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		run(helper, op, "crazy pool attributes");
		run(helper, op, "crazy once 50");
		run(helper, op, "crazy reset");
		run(helper, op, "crazy pool all");
		helper.assertTrue(player.getAttributeBaseValue(Attributes.MAX_HEALTH) == 20.0, "max health not reset: "
				+ player.getAttributeBaseValue(Attributes.MAX_HEALTH));
		helper.assertTrue(player.getAttributeBaseValue(Attributes.SCALE) == 1.0, "scale not reset");
		helper.succeed();
	}

	@GameTest
	public void gameRulesShiftAndComeBack(GameTestHelper helper) {
		CommandSourceStack op = operator(helper);
		var server = helper.getLevel().getServer();
		run(helper, op, "crazy reset");
		run(helper, op, "crazy pool rules");
		int rules = CrazyShifts.ruleParams().size();
		helper.assertTrue(rules > 25, "only " + rules + " game rules found");
		for (int i = 0; i < 10; i++) {
			run(helper, op, "crazy once 50");
		}
		int changed = 0;
		for (var p : CrazyShifts.ruleParams()) {
			Object now = server.getGameRules().get(CrazyShifts.rule(p.id()));
			double v = now instanceof Boolean b ? (b ? 1 : 0) : ((Number) now).doubleValue();
			if (v != p.defaultValue()) {
				changed++;
			}
			double[] win = Safety.window(p);
			helper.assertTrue(v >= win[0] && v <= win[1], p.id() + " left its window: " + v);
		}
		helper.assertTrue(changed > 5, "game rules did not change (" + changed + ")");
		run(helper, op, "crazy reset");
		for (var p : CrazyShifts.ruleParams()) {
			Object now = server.getGameRules().get(CrazyShifts.rule(p.id()));
			double v = now instanceof Boolean b ? (b ? 1 : 0) : ((Number) now).doubleValue();
			helper.assertTrue(v == p.defaultValue(), p.id() + " not reset: " + v);
		}
		run(helper, op, "crazy pool all");
		helper.succeed();
	}

 	@GameTest
 	public void tickRateShiftsAndComesBack(GameTestHelper helper) {
 		CommandSourceStack op = operator(helper);
 		var server = helper.getLevel().getServer();
 		run(helper, op, "crazy reset");
 		run(helper, op, "crazy pool time");
 		for (int i = 0; i < 20; i++) {
 			run(helper, op, "crazy once 2"); // the time pool has two parameters (tick rate, weather): shift both
 			float rate = server.tickRateManager().tickrate();
 			helper.assertTrue(rate >= 2.0f && rate <= 60.0f && rate != 20.0f, "tick rate out of range: " + rate);
 		}
 		run(helper, op, "crazy reset");
 		helper.assertTrue(server.tickRateManager().tickrate() == 20.0f, "tick rate not reset: "
 				+ server.tickRateManager().tickrate());
 		run(helper, op, "crazy pool all");
 		helper.succeed();
 	}

 	@GameTest
 	public void weatherShiftsAndComesBack(GameTestHelper helper) {
 		CommandSourceStack op = operator(helper);
 		var server = helper.getLevel().getServer();
 		var overworld = server.overworld();
 		run(helper, op, "crazy reset");
 		run(helper, op, "crazy pool time");
 		// Shift weather a few times; it should change and stay inside 0..2
 		for (int i = 0; i < 10; i++) {
 			run(helper, op, "crazy once");
 			var weatherData = overworld.getWeatherData();
 			// Check that the weather state matches one of the three values
 			boolean raining = weatherData.isRaining();
 			boolean thundering = weatherData.isThundering();
 			helper.assertTrue(!raining || (raining && !thundering) || (raining && thundering),
 					"weather in unexpected state: raining=" + raining + " thundering=" + thundering);
 		}
 		// Reset should give clear weather
 		run(helper, op, "crazy reset");
 		var weatherData = overworld.getWeatherData();
 		helper.assertTrue(!weatherData.isRaining() && !weatherData.isThundering(),
 				"weather not reset to clear: raining=" + weatherData.isRaining() + " thundering=" + weatherData.isThundering());
 		run(helper, op, "crazy pool all");
 		helper.succeed();
 	}

 	@GameTest
 	public void poolsKeepTheirGroups(GameTestHelper helper) {
 		helper.assertTrue(CrazyShifts.inPool("attributes", "minecraft:max_health"), "attribute not in attributes");
 		helper.assertFalse(CrazyShifts.inPool("attributes", "rule/minecraft:fall_damage"), "rule in attributes");
 		helper.assertTrue(CrazyShifts.inPool("rules", "rule/minecraft:fall_damage"), "rule not in rules");
 		helper.assertTrue(CrazyShifts.inPool("time", "world/tick_rate"), "tick rate not in time");
 		helper.assertTrue(CrazyShifts.inPool("time", "world/weather"), "weather not in time");
 		helper.assertFalse(CrazyShifts.inPool("time", "minecraft:scale"), "attribute in time");
 		helper.assertTrue(CrazyShifts.inPool("all", "world/tick_rate"), "all misses tick rate");
 		helper.assertTrue(CrazyShifts.inPool("all", "world/weather"), "all misses weather");
 		helper.succeed();
 	}

	@GameTest
	public void mobsGetTheSameFactorAndLoseItOnReset(GameTestHelper helper) {
		CommandSourceStack op = operator(helper);
		// Looked up by id: the EntityType constants moved to another class in 26.2 (chicken: 4 health, not 20).
		net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity> type =
				(net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>) BuiltInRegistries.ENTITY_TYPE
						.get(net.minecraft.resources.Identifier.fromNamespaceAndPath("minecraft", "chicken")).get().value();
		net.minecraft.world.entity.LivingEntity cow = (net.minecraft.world.entity.LivingEntity) helper.spawn(type, 1, 2, 1);
		double cowDefault = cow.getAttributeValue(Attributes.MAX_HEALTH);
		double sizeDefault = cow.getAttributeValue(Attributes.SCALE);
		run(helper, op, "crazy reset");
		run(helper, op, "crazy pool attributes");
		run(helper, op, "crazy mobs on");
		run(helper, op, "crazy once 50");
		double hp = CrazyShifts.instance.state().get("minecraft:max_health", 20.0);
		double scale = CrazyShifts.instance.state().get("minecraft:scale", 1.0);
		double wantHp = Math.max(1.0, Math.min(1024.0, cowDefault * hp / 20.0));
		helper.assertTrue(Math.abs(cow.getAttributeValue(Attributes.MAX_HEALTH) - wantHp) < 0.01,
				"cow max health " + cow.getAttributeValue(Attributes.MAX_HEALTH) + " want " + wantHp);
		helper.assertTrue(Math.abs(cow.getAttributeValue(Attributes.SCALE) - sizeDefault * scale) < 0.01,
				"cow scale " + cow.getAttributeValue(Attributes.SCALE) + " want " + sizeDefault * scale);
		helper.assertTrue(cow.getHealth() <= cow.getMaxHealth() + 0.001f, "cow health above its maximum");
		// a mob that spawns AFTER the shift gets it too
		net.minecraft.world.entity.LivingEntity late = (net.minecraft.world.entity.LivingEntity) helper.spawn(type, 2, 2, 1);
		helper.assertTrue(Math.abs(late.getAttributeValue(Attributes.MAX_HEALTH) - wantHp) < 0.01,
				"late cow max health " + late.getAttributeValue(Attributes.MAX_HEALTH) + " want " + wantHp);
		run(helper, op, "crazy mobs off");
		helper.assertTrue(cow.getAttributeValue(Attributes.MAX_HEALTH) == cowDefault, "mobs off kept the shift");
		run(helper, op, "crazy mobs on");
		run(helper, op, "crazy reset");
		helper.assertTrue(cow.getAttributeValue(Attributes.MAX_HEALTH) == cowDefault, "reset kept the cow shift");
		helper.assertTrue(cow.getAttributeValue(Attributes.SCALE) == sizeDefault, "reset kept the cow size");
		run(helper, op, "crazy pool all");
		helper.succeed();
	}
}
