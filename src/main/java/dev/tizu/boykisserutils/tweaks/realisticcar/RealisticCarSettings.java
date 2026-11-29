package dev.tizu.boykisserutils.tweaks.realisticcar;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

public final class RealisticCarSettings {

	public static final String CAR_TAG = "bku__car";
	public static final String DISMOUNT_TAG = "bku_kill_on_dismount";

	public static final float DEFAULT_MAX_BPS = 55.555557f; // 200 km/h
	public static final float MAX_SPEED_BPS = 343f;
	static final float MIN_LIMIT_BPS = 10f / 3.6f;
	static final float DEFAULT_LIMIT_BPS = 14f; // 50 km/h
	static final float TURN_KNEE_BPS = 80f / 3.6f; // tightest radius up to here

	static final float SOUND_OFF = 0f;
	static final float SOUND_QUIET = 0.75f;
	static final float SOUND_NORMAL = 1.25f;
	static final float SOUND_LOUD = 2f;

	static final NamespacedKey HANDLING_KEY = key("realistic_car_handling");

	private static final NamespacedKey MAX_SPEED = key("car_max_speed");
	private static final NamespacedKey SPEED_LIMIT = key("car_speed_limit");
	private static final NamespacedKey COLOR = key("car_color");
	private static final NamespacedKey STYLE = key("car_style");
	private static final NamespacedKey SOUNDS = key("realistic_car_sounds");
	private static final NamespacedKey DEBUG = key("realistic_car_debug");
	private static final NamespacedKey CRASHES = key("realistic_car_crashes");

	// Radii apply at TURN_KNEE_BPS and DEFAULT_MAX_BPS respectively.
	record Handling(
		float accelBase,
		float accelDrag,
		float brakeBase,
		float brakeGrowth,
		float coastRetention,
		float coastFriction,
		float reverseFactor,
		float steerSmoothing,
		float cornerSlowdown,
		float turnRadiusSlowBlocks,
		float turnRadiusFastBlocks,
		float gripSlow,
		float gripFast,
		float reverseGrip
	) {
		float turnRadius(float bps) {
			var ratio = clamp(
				(Math.abs(bps) - TURN_KNEE_BPS) /
				(DEFAULT_MAX_BPS - TURN_KNEE_BPS),
				0f,
				1f
			);
			return turnRadiusSlowBlocks +
				(turnRadiusFastBlocks - turnRadiusSlowBlocks) * ratio;
		}
	}

	public enum HandlingKind {
		REAL(
			new Handling(
				0.2f,
				0.19f,
				0.45f,
				0.012f,
				0.99f,
				0.01f,
				0.35f,
				0.12f,
				0.35f,
				5.5f,
				18f,
				0.18f,
				0.01f,
				0.6f
			)
		),
		ARCADE(
			new Handling(
				0.4f,
				0.38f,
				1.2f,
				0.03f,
				0.96f,
				0.05f,
				0.4f,
				0.24f,
				0.1f,
				6.5f,
				26f,
				0.42f,
				0.28f,
				0.8f
			)
		);

		final Handling handling;

		HandlingKind(Handling handling) {
			this.handling = handling;
		}
	}

	private RealisticCarSettings() {}

	static float maxBps(Player player) {
		return clampMax(getFloat(pdc(player), MAX_SPEED, DEFAULT_MAX_BPS));
	}

	static void maxBps(Player player, float bps) {
		setFloat(pdc(player), MAX_SPEED, clampMax(bps));
	}

	static float limitBps(Player player) {
		var max = maxBps(player);
		return clampLimit(
			getFloat(
				pdc(player),
				SPEED_LIMIT,
				Math.min(DEFAULT_LIMIT_BPS, max)
			),
			max
		);
	}

	static void limitBps(Player player, float bps) {
		setFloat(pdc(player), SPEED_LIMIT, clampLimit(bps, maxBps(player)));
	}

	public static Horse.Color color(Player player) {
		return getEnum(
			pdc(player),
			COLOR,
			Horse.Color.class,
			defaultColor(player)
		);
	}

	static void color(Player player, Horse.Color color) {
		pdc(player).set(COLOR, PersistentDataType.STRING, color.name());
	}

	public static Horse.Style style(Player player) {
		return getEnum(
			pdc(player),
			STYLE,
			Horse.Style.class,
			defaultStyle(player)
		);
	}

	static void style(Player player, Horse.Style style) {
		pdc(player).set(STYLE, PersistentDataType.STRING, style.name());
	}

	static float sounds(Player player) {
		return clamp(
			getFloat(pdc(player), SOUNDS, SOUND_QUIET),
			SOUND_OFF,
			SOUND_LOUD
		);
	}

	static void sounds(Player player, float level) {
		setFloat(pdc(player), SOUNDS, clamp(level, SOUND_OFF, SOUND_LOUD));
	}

	static boolean debug(Player player) {
		return getBool(pdc(player), DEBUG, false);
	}

	static void debug(Player player, boolean enabled) {
		setBool(pdc(player), DEBUG, enabled);
	}

	static boolean crashes(Player player) {
		return getBool(pdc(player), CRASHES, true);
	}

	static void crashes(Player player, boolean enabled) {
		setBool(pdc(player), CRASHES, enabled);
	}

	static HandlingKind handlingKind(Player player) {
		return getEnum(
			pdc(player),
			HANDLING_KEY,
			HandlingKind.class,
			HandlingKind.REAL
		);
	}

	static void handling(Player player, HandlingKind kind) {
		pdc(player).set(HANDLING_KEY, PersistentDataType.STRING, kind.name());
	}

	static String formatSpeed(float bps) {
		return Math.round(bps * 3.6f) + " km/h";
	}

	private static float clampMax(float bps) {
		return Math.max(MIN_LIMIT_BPS, Math.min(bps, MAX_SPEED_BPS));
	}

	private static float clampLimit(float bps, float max) {
		return Math.max(MIN_LIMIT_BPS, Math.min(bps, max));
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	private static Horse.Color defaultColor(Player player) {
		var values = Horse.Color.values();
		return values[
			Math.floorMod(player.getUniqueId().hashCode(), values.length)
		];
	}

	private static Horse.Style defaultStyle(Player player) {
		var values = Horse.Style.values();
		return values[
			Math.floorMod(player.getUniqueId().hashCode(), values.length)
		];
	}

	private static <E extends Enum<E>> E getEnum(
		PersistentDataContainer pdc,
		NamespacedKey key,
		Class<E> type,
		E def
	) {
		var stored = pdc.get(key, PersistentDataType.STRING);
		if (stored == null) return def;
		try {
			return Enum.valueOf(type, stored);
		} catch (IllegalArgumentException ignored) {
			return def;
		}
	}

	private static float getFloat(
		PersistentDataContainer pdc,
		NamespacedKey key,
		float def
	) {
		var stored = pdc.get(key, PersistentDataType.FLOAT);
		return stored != null ? stored : def;
	}

	private static boolean getBool(
		PersistentDataContainer pdc,
		NamespacedKey key,
		boolean def
	) {
		var stored = pdc.get(key, PersistentDataType.BOOLEAN);
		return stored != null ? stored : def;
	}

	private static void setFloat(
		PersistentDataContainer pdc,
		NamespacedKey key,
		float value
	) {
		pdc.set(key, PersistentDataType.FLOAT, value);
	}

	private static void setBool(
		PersistentDataContainer pdc,
		NamespacedKey key,
		boolean value
	) {
		pdc.set(key, PersistentDataType.BOOLEAN, value);
	}

	private static PersistentDataContainer pdc(Player player) {
		return player.getPersistentDataContainer();
	}

	private static NamespacedKey key(String value) {
		return new NamespacedKey("boykisserutils", value);
	}
}
