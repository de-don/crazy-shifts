package io.github.dedon.crazyshifts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShiftLogicTest {
	private static final ShiftPlanner.Param HEALTH = new ShiftPlanner.Param("minecraft:max_health", 20, 1, 1024);
	private static final ShiftPlanner.Param SCALE = new ShiftPlanner.Param("minecraft:scale", 1, 0.0625, 16);
	private static final ShiftPlanner.Param LUCK = new ShiftPlanner.Param("minecraft:luck", 0, -1024, 1024);
	private static final ShiftPlanner.Param SPEED = new ShiftPlanner.Param("minecraft:movement_speed", 0.1, 0, 1024);

	@Test
	void newValuesAlwaysStayInsideTheSafeWindow() {
		ShiftPlanner planner = new ShiftPlanner(new Random(1));
		for (ShiftPlanner.Param p : List.of(HEALTH, SCALE, LUCK, SPEED)) {
			double[] win = Safety.window(p);
			for (int i = 0; i < 5000; i++) {
				double v = planner.newValue(p, 3.0);
				assertTrue(v >= win[0] && v <= win[1], p.id() + " out of window: " + v);
			}
		}
	}

	@Test
	void healthNeverGoesBelowHalfAHeartAndSizeStaysPlayable() {
		ShiftPlanner planner = new ShiftPlanner(new Random(2));
		for (int i = 0; i < 5000; i++) {
			assertTrue(planner.newValue(HEALTH, 3.0) >= 1.0);
			double s = planner.newValue(SCALE, 3.0);
			assertTrue(s >= 0.1 && s <= 8.0, "scale " + s);
		}
	}

	@Test
	void zeroMadnessKeepsTheDefault() {
		ShiftPlanner planner = new ShiftPlanner(new Random(3));
		assertEquals(20.0, planner.newValue(HEALTH, 0.0));
		assertEquals(1.0, planner.newValue(SCALE, 0.0));
	}

	@Test
	void madnessWidensTheSpread() {
		double mild = spread(0.3), wild = spread(1.0);
		assertTrue(wild > mild, "wild " + wild + " mild " + mild);
	}

	private static double spread(double madness) {
		ShiftPlanner planner = new ShiftPlanner(new Random(4));
		double max = 0;
		for (int i = 0; i < 2000; i++) {
			max = Math.max(max, Math.abs(Math.log(planner.newValue(SPEED, madness) / 0.1)));
		}
		return max;
	}

	@Test
	void planPicksDistinctParametersAndUsesCurrentValues() {
		ShiftPlanner planner = new ShiftPlanner(new Random(5));
		List<ShiftPlanner.Shift> shifts = planner.plan(List.of(HEALTH, SCALE, LUCK), id -> 7.0, 2, 1.0);
		assertEquals(2, shifts.size());
		assertFalse(shifts.get(0).id().equals(shifts.get(1).id()));
		assertEquals(7.0, shifts.get(0).oldValue());
		// asking for more than exist gives all of them
		assertEquals(3, planner.plan(List.of(HEALTH, SCALE, LUCK), id -> 0, 9, 1.0).size());
	}

	@Test
	void stateRoundTripsThroughJsonAndAFile(@TempDir Path dir) throws Exception {
		ShiftState s = new ShiftState();
		s.set("minecraft:max_health", 4.0);
		s.set("minecraft:scale", 2.5);
		s.set("minecraft:gravity", 0.012);
		assertEquals(s.values(), ShiftState.fromJson(s.toJson()).values());

		Path f = dir.resolve("crazyshifts.json");
		s.save(f);
		assertEquals(s.values(), ShiftState.load(f).values());
		assertFalse(Files.exists(dir.resolve("crazyshifts.json.tmp")));
	}

	@Test
	void damagedStateFileNeverBreaksALoad(@TempDir Path dir) throws Exception {
		Path f = dir.resolve("crazyshifts.json");
		Files.writeString(f, "{\"minecraft:max_health\":4.0, junk, \"x\": NaN, \"minecraft:scale\": 3}");
		ShiftState s = ShiftState.load(f);
		assertEquals(4.0, s.get("minecraft:max_health", 0));
		assertEquals(3.0, s.get("minecraft:scale", 0));
		assertEquals(0.0, ShiftState.load(dir.resolve("missing.json")).get("anything", 0));
	}

	@Test
	void zeroDefaultParametersStayInATamedRange() {
		ShiftPlanner planner = new ShiftPlanner(new Random(6));
		ShiftPlanner.Param absorption = new ShiftPlanner.Param("minecraft:max_absorption", 0, 0, 2048);
		ShiftPlanner.Param mining = new ShiftPlanner.Param("minecraft:mining_efficiency", 0, 0, 1024);
		for (int i = 0; i < 3000; i++) {
			assertTrue(planner.newValue(absorption, 3.0) <= 60.0);
			assertTrue(planner.newValue(mining, 3.0) <= 100.0);
		}
	}

	@Test
	void aShiftNeverLeavesTheValueUnchanged() {
		ShiftPlanner planner = new ShiftPlanner(new Random(7));
		for (int i = 0; i < 2000; i++) {
			for (ShiftPlanner.Shift s : planner.plan(List.of(SPEED, HEALTH, SCALE), id -> 1.0, 3, 0.05)) {
				assertFalse(s.oldValue() == s.newValue(), s.toString());
			}
		}
	}

	@Test
	void anUntouchedParameterFallsBackToItsDefault() {
		assertEquals(20.0, new ShiftState().get("minecraft:max_health", 20.0));
	}

	@Test
	void flagsFlipAndIntegersStayWhole() {
		ShiftPlanner planner = new ShiftPlanner(new Random(8));
		ShiftPlanner.Param flag = new ShiftPlanner.Param("rule/minecraft:fall_damage", 1, 0, 1, ShiftPlanner.Kind.FLAG);
		ShiftPlanner.Param count = new ShiftPlanner.Param("rule/minecraft:max_entity_cramming", 24, 0, 240,
				ShiftPlanner.Kind.INTEGER);
		boolean on = false, off = false;
		for (int i = 0; i < 500; i++) {
			double f = planner.newValue(flag, 1.0);
			assertTrue(f == 0.0 || f == 1.0);
			on |= f == 1.0;
			off |= f == 0.0;
			double n = planner.newValue(count, 3.0);
			assertEquals(Math.rint(n), n);
			assertTrue(n >= 0 && n <= 100, "cramming " + n);
		}
		assertTrue(on && off);
		assertEquals(1.0, planner.newValue(flag, 0.0));
		// a flag shift always flips: current 1 -> new 0
		for (int i = 0; i < 200; i++) {
			assertEquals(0.0, planner.plan(List.of(flag), id -> 1.0, 1, 1.0).get(0).newValue());
		}
	}

 	@Test
 	void tickRateIsKeptPlayable() {
 		ShiftPlanner planner = new ShiftPlanner(new Random(9));
 		ShiftPlanner.Param rate = new ShiftPlanner.Param("world/tick_rate", 20, 1, 10000);
 		for (int i = 0; i < 3000; i++) {
 			double v = planner.newValue(rate, 3.0);
 			assertTrue(v >= 2.0 && v <= 60.0, "tick rate " + v);
 		}
 	}

 	@Test
 	void weatherStaysInRangeAndChanges() {
 		ShiftPlanner planner = new ShiftPlanner(new Random(10));
 		ShiftPlanner.Param weather = new ShiftPlanner.Param("world/weather", 0, 0, 2, ShiftPlanner.Kind.INTEGER);
 		double[] win = Safety.window(weather);
 		assertEquals(0.0, win[0]);
 		assertEquals(2.0, win[1]);
 		boolean saw0 = false, saw1 = false, saw2 = false;
 		for (int i = 0; i < 2000; i++) {
 			double v = planner.newValue(weather, 3.0);
 			assertTrue(v >= 0.0 && v <= 2.0, "weather " + v);
 			if (v == 0.0) saw0 = true;
 			else if (v == 1.0) saw1 = true;
 			else if (v == 2.0) saw2 = true;
 		}
 		assertTrue(saw0 && saw1 && saw2, "not all weather values produced");
 	}

 	@Test
 	void weatherShiftNeverEqualsCurrent() {
 		ShiftPlanner planner = new ShiftPlanner(new Random(11));
 		ShiftPlanner.Param weather = new ShiftPlanner.Param("world/weather", 0, 0, 2, ShiftPlanner.Kind.INTEGER);
 		for (double current : new double[] { 0.0, 1.0, 2.0 }) {
 			for (int i = 0; i < 500; i++) {
 				List<ShiftPlanner.Shift> shifts = planner.plan(List.of(weather), id -> current, 1, 1.0);
 				assertEquals(1, shifts.size());
 				assertNotEquals(current, shifts.get(0).newValue(), "weather shift produced same value: " + current);
 			}
 		}
 	}
 }
