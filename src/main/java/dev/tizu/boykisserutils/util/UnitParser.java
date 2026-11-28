package dev.tizu.boykisserutils.util;

import java.util.Locale;
import java.util.Map;

/** Parses quantities made up of several [number][unit] pairs. */
final class UnitParser {
	private UnitParser() {}

	/**
	 * Parses e.g. {@code 3km200m} or {@code 1h20m} into a total amount.
	 *
	 * <p>Whitespace is ignored, a unit without a number counts as one, and a
	 * trailing number without a unit uses {@code fallbackUnit}. If no fallback
	 * is given, every number needs a unit.
	 *
	 * @throws IllegalStateException If the input is invalid.
	 */
	static double parse(String input, Map<String, ? extends Number> multipliers,
			String fallbackUnit) {
		var s = input.replaceAll("\\s+", "");
		if (s.isEmpty())
			throw new IllegalStateException("Expected [number][unit] pairs");

		double total = 0;
		int pos = 0;
		while (pos < s.length()) {
			int start = pos;
			if (s.charAt(pos) == '-' || s.charAt(pos) == '+')
				pos++;

			int digits = 0;
			boolean dot = false;
			while (pos < s.length()) {
				var c = s.charAt(pos);
				if (Character.isDigit(c)) {
					digits++;
					pos++;
				} else if (c == '.' && !dot) {
					dot = true;
					pos++;
				} else {
					break;
				}
			}

			double num;
			if (digits > 0) {
				num = Double.parseDouble(s.substring(start, pos));
			} else if (pos == start && isUnitChar(s.charAt(start))) {
				num = 1; // e.g. "km" or "h"
			} else {
				throw new IllegalStateException("Expected number at position " + (start + 1));
			}

			int unitStart = pos;
			while (pos < s.length() && isUnitChar(s.charAt(pos)))
				pos++;

			String unit;
			if (unitStart == pos) {
				if (pos != s.length() || fallbackUnit == null)
					throw new IllegalStateException("Expected unit at position " + (pos + 1));
				unit = fallbackUnit;
			} else {
				unit = s.substring(unitStart, pos).toLowerCase(Locale.ROOT);
			}

			Number multiplier = multipliers.get(unit);
			if (multiplier == null)
				throw new IllegalStateException("Invalid unit, expected one of: " +
						String.join(", ", multipliers.keySet()));

			total += num * multiplier.doubleValue();
		}
		return total;
	}

	private static boolean isUnitChar(char c) {
		return Character.isLetter(c) || c == '%';
	}
}
