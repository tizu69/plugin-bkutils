package dev.tizu.boykisserutils.util;

import java.util.List;
import java.util.Map;

public class TimeUnits {
	// how many ticks is 1 [x]?
	private static final Map<String, Integer> MAP = Map.ofEntries(
			Map.entry("t", 1),
			Map.entry("s", 20),
			Map.entry("m", 1200),
			Map.entry("h", 72000));

	/**
	 * Parses a string into a tick count.
	 *
	 * @param s The string to parse, of format [num][unit][num][unit]...
	 * @returns The parsed duration in ticks.
	 * @exception IllegalStateException If the string is invalid.
	 */
	public static int parse(String s) {
		var ticks = UnitParser.parse(s, MAP, null);
		if (ticks < 0)
			throw new IllegalStateException("Duration cannot be negative");
		return (int) Math.round(ticks);
	}

	/**
	 * Unparses a tick count into a string, using the largest full units possible,
	 * in the form [num][unit][num][unit]...
	 */
	public static String unparse(int ticks) {
		if (ticks <= 0)
			return ticks + "t";

		StringBuilder result = new StringBuilder();
		int remaining = ticks;
		List<Map.Entry<String, Integer>> units = MAP.entrySet().stream()
				.sorted((a, b) -> Integer.compare(b.getValue(), a.getValue()))
				.toList();
		for (Map.Entry<String, Integer> entry : units) {
			String unit = entry.getKey();
			int unitTicks = entry.getValue();
			int count = remaining / unitTicks;
			if (count > 0) {
				result.append(count).append(unit);
				remaining %= unitTicks;
			}
		}
		return result.toString();
	}

}
