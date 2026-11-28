package dev.tizu.boykisserutils.tweaks.realisticcar;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.tizu.boykisserutils.util.DistanceUnits;
import dev.tizu.boykisserutils.util.TimeUnits;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

public final class RealisticCarCommand {

	private static final NamespacedKey LAST_HELP_KEY = new NamespacedKey(
		"boykisserutils",
		"last_realistic_car_use"
	);
	private static final long HELP_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000;

	private static final SuggestionProvider<CommandSourceStack> STYLE_SUGGESTIONS =
		(ctx, b) -> suggestEnum(Horse.Style.class, b);
	private static final SuggestionProvider<CommandSourceStack> COLOR_SUGGESTIONS =
		(ctx, b) -> suggestEnum(Horse.Color.class, b);

	public static final LiteralArgumentBuilder<CommandSourceStack> COMMAND =
		Commands.literal("realisticcar")
			.then(Commands.literal("help").executes(RealisticCarCommand::help))
			.then(
				Commands.literal("max")
					.executes(RealisticCarCommand::showMax)
					.then(
						Commands.argument(
							"speed",
							StringArgumentType.greedyString()
						).executes(RealisticCarCommand::setMax)
					)
			)
			.then(
				Commands.literal("style")
					.executes(RealisticCarCommand::showStyle)
					.then(
						Commands.argument("style", StringArgumentType.string())
							.suggests(STYLE_SUGGESTIONS)
							.executes(ctx -> setStyle(ctx, false))
							.then(
								Commands.argument(
									"color",
									StringArgumentType.string()
								)
									.suggests(COLOR_SUGGESTIONS)
									.executes(ctx -> setStyle(ctx, true))
							)
					)
			)
			.then(
				Commands.literal("sounds")
					.executes(RealisticCarCommand::showSounds)
					.then(
						Commands.literal("off").executes(ctx ->
							setSounds(ctx, RealisticCarSettings.SOUND_OFF)
						)
					)
					.then(
						Commands.literal("quieter").executes(ctx ->
							setSounds(ctx, RealisticCarSettings.SOUND_QUIET)
						)
					)
					.then(
						Commands.literal("normal").executes(ctx ->
							setSounds(ctx, RealisticCarSettings.SOUND_NORMAL)
						)
					)
					.then(
						Commands.literal("louder").executes(ctx ->
							setSounds(ctx, RealisticCarSettings.SOUND_LOUD)
						)
					)
			)
			.then(
				Commands.literal("handling")
					.executes(RealisticCarCommand::showHandling)
					.then(
						Commands.literal("real").executes(ctx ->
							setHandling(
								ctx,
								RealisticCarSettings.HandlingKind.REAL
							)
						)
					)
					.then(
						Commands.literal("arcade").executes(ctx ->
							setHandling(
								ctx,
								RealisticCarSettings.HandlingKind.ARCADE
							)
						)
					)
			)
			.then(
				Commands.literal("crashes")
					.executes(RealisticCarCommand::showCrashes)
					.then(
						Commands.literal("on").executes(ctx ->
							setCrashes(ctx, true)
						)
					)
					.then(
						Commands.literal("off").executes(ctx ->
							setCrashes(ctx, false)
						)
					)
			)
			.then(
				Commands.literal("debug")
					.executes(RealisticCarCommand::showDebug)
					.then(
						Commands.literal("on").executes(ctx ->
							setDebug(ctx, true)
						)
					)
					.then(
						Commands.literal("off").executes(ctx ->
							setDebug(ctx, false)
						)
					)
			)
			.executes(RealisticCarCommand::spawn);

	private RealisticCarCommand() {}

	private static int spawn(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;

		var maxBps = RealisticCarSettings.maxBps(player);
		var limitBps = Math.max(
			RealisticCarSettings.MIN_LIMIT_BPS,
			Math.min(RealisticCarSettings.limitBps(player), maxBps)
		);
		var handling = RealisticCarSettings.handlingKind(player);

		player
			.getWorld()
			.spawnEntity(
				player.getLocation(),
				EntityType.HORSE,
				SpawnReason.COMMAND,
				e -> {
					var horse = (Horse) e;
					horse.setColor(RealisticCarSettings.color(player));
					horse.setStyle(RealisticCarSettings.style(player));
					horse.customName(
						player
							.displayName()
							.append(Component.text("'s vroom vroom"))
					);
					horse
						.getInventory()
						.setSaddle(ItemStack.of(Material.SADDLE));
					horse
						.getAttribute(Attribute.FALL_DAMAGE_MULTIPLIER)
						.setBaseValue(0);
					horse
						.getAttribute(Attribute.JUMP_STRENGTH)
						.setBaseValue(RealisticCarTweak.JUMP_IMPULSE);
					horse.getAttribute(Attribute.STEP_HEIGHT).setBaseValue(2);
					horse
						.getAttribute(Attribute.MOVEMENT_SPEED)
						.setBaseValue(0);
					horse.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);
					horse.setHealth(1024);
					horse.addScoreboardTag(RealisticCarSettings.CAR_TAG);
					horse.addScoreboardTag(RealisticCarSettings.DISMOUNT_TAG);
					horse.setTamed(true);
					horse.setInvulnerable(true);
					RealisticCarTweak.applyTo(
						horse,
						maxBps,
						limitBps,
						handling
					);
					horse.addPassenger(player);
				}
			);

		showHelpIfDue(player);
		return Command.SINGLE_SUCCESS;
	}

	private static int help(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		sendHelp(player);
		markHelpShown(player);
		return Command.SINGLE_SUCCESS;
	}

	private static int showMax(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Your car's max speed is ").append(
				Component.text(
					RealisticCarSettings.formatSpeed(
						RealisticCarSettings.maxBps(player)
					),
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setMax(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		float bps;
		try {
			bps = parseSpeedBps(context.getArgument("speed", String.class));
		} catch (IllegalStateException e) {
			error(context, e.getMessage());
			return Command.SINGLE_SUCCESS;
		}
		RealisticCarSettings.maxBps(player, bps);
		var limit = Math.min(RealisticCarSettings.limitBps(player), bps);
		RealisticCarSettings.limitBps(player, limit);
		var state = RealisticCarTweak.findCar(player);
		if (state != null) {
			RealisticCarTweak.setTopSpeed(state, bps);
			RealisticCarTweak.setLimit(state, player, limit);
		}
		player.sendMessage(
			Component.text("Car max speed set to ").append(
				Component.text(
					RealisticCarSettings.formatSpeed(bps),
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int showStyle(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Your car's style is ")
				.append(
					Component.text(
						RealisticCarSettings.style(player).name(),
						NamedTextColor.AQUA
					)
				)
				.append(Component.text(" and color is ", NamedTextColor.GRAY))
				.append(
					Component.text(
						RealisticCarSettings.color(player).name(),
						NamedTextColor.AQUA
					)
				)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setStyle(
		CommandContext<CommandSourceStack> context,
		boolean withColor
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		Horse.Style style;
		try {
			style = parseEnum(
				Horse.Style.class,
				context.getArgument("style", String.class),
				"style"
			);
		} catch (IllegalStateException e) {
			error(context, e.getMessage());
			return Command.SINGLE_SUCCESS;
		}
		Horse.Color color = null;
		if (withColor) {
			try {
				color = parseEnum(
					Horse.Color.class,
					context.getArgument("color", String.class),
					"color"
				);
			} catch (IllegalStateException e) {
				error(context, e.getMessage());
				return Command.SINGLE_SUCCESS;
			}
		}

		RealisticCarSettings.style(player, style);
		var state = RealisticCarTweak.findCar(player);
		if (state != null && state.vehicle instanceof Horse horse) {
			horse.setStyle(style);
			if (color != null) {
				RealisticCarSettings.color(player, color);
				horse.setColor(color);
			}
		} else if (color != null) RealisticCarSettings.color(player, color);

		var msg = Component.text("Car style set to ").append(
			Component.text(style.name(), NamedTextColor.AQUA)
		);
		if (color != null) msg = msg
			.append(Component.text(" and color set to "))
			.append(Component.text(color.name(), NamedTextColor.AQUA));
		player.sendMessage(msg);
		return Command.SINGLE_SUCCESS;
	}

	private static int showSounds(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Car sounds are ").append(
				Component.text(
					soundName(RealisticCarSettings.sounds(player)),
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setSounds(
		CommandContext<CommandSourceStack> context,
		float level
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		RealisticCarSettings.sounds(player, level);
		player.sendMessage(
			Component.text("Car sounds set to ").append(
				Component.text(soundName(level), NamedTextColor.AQUA)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int showHandling(
		CommandContext<CommandSourceStack> context
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Your car handling is ").append(
				Component.text(
					RealisticCarSettings.handlingKind(player)
						.name()
						.toLowerCase(Locale.ROOT),
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setHandling(
		CommandContext<CommandSourceStack> context,
		RealisticCarSettings.HandlingKind kind
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		RealisticCarSettings.handling(player, kind);
		var state = RealisticCarTweak.findCar(player);
		if (state != null) RealisticCarTweak.setHandling(state, kind);
		player.sendMessage(
			Component.text("Car handling set to ").append(
				Component.text(
					kind.name().toLowerCase(Locale.ROOT),
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int showCrashes(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Car crashes are ").append(
				Component.text(
					RealisticCarSettings.crashes(player)
						? "enabled"
						: "disabled",
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setCrashes(
		CommandContext<CommandSourceStack> context,
		boolean enabled
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		RealisticCarSettings.crashes(player, enabled);
		player.sendMessage(
			Component.text("Car crashes turned ").append(
				Component.text(enabled ? "on" : "off", NamedTextColor.AQUA)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int showDebug(CommandContext<CommandSourceStack> context) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		player.sendMessage(
			Component.text("Debug markers are ").append(
				Component.text(
					RealisticCarSettings.debug(player) ? "on" : "off",
					NamedTextColor.AQUA
				)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static int setDebug(
		CommandContext<CommandSourceStack> context,
		boolean enabled
	) {
		var player = player(context);
		if (player == null) return Command.SINGLE_SUCCESS;
		RealisticCarSettings.debug(player, enabled);
		player.sendMessage(
			Component.text("Debug markers turned ").append(
				Component.text(enabled ? "on" : "off", NamedTextColor.AQUA)
			)
		);
		return Command.SINGLE_SUCCESS;
	}

	private static Player player(CommandContext<CommandSourceStack> context) {
		if (context.getSource().getExecutor() instanceof Player p) return p;
		error(context, "Only players can use this command!");
		return null;
	}

	private static void error(
		CommandContext<CommandSourceStack> context,
		String message
	) {
		context
			.getSource()
			.getSender()
			.sendMessage(Component.text(message, NamedTextColor.RED));
	}

	private static void showHelpIfDue(Player player) {
		var data = player.getPersistentDataContainer();
		var last = data.get(LAST_HELP_KEY, PersistentDataType.LONG);
		if (
			last == null || System.currentTimeMillis() - last > HELP_INTERVAL_MS
		) {
			sendHelp(player);
			markHelpShown(player);
		}
	}

	private static void markHelpShown(Player player) {
		player
			.getPersistentDataContainer()
			.set(
				LAST_HELP_KEY,
				PersistentDataType.LONG,
				System.currentTimeMillis()
			);
	}

	private static void sendHelp(Player player) {
		player.sendMessage(
			Component.text(
				"Check subcommands for settings. Controls:",
				NamedTextColor.LIGHT_PURPLE
			)
				.append(helpLine("  W / S: accelerate / brake & reverse"))
				.append(helpLine("  A / D: steer"))
				.append(helpLine("  Space: jump"))
				.append(helpLine("  Ctrl + W / S: change speed limit (saved)"))
				.append(helpLine("  Shift (moving): Cruise Control"))
				.append(helpLine("  Shift (stopped): Dismount"))
		);
	}

	private static Component helpLine(String text) {
		return Component.newline().append(
			Component.text(text, NamedTextColor.GRAY)
		);
	}

	private static String soundName(float level) {
		if (level == RealisticCarSettings.SOUND_OFF) return "off";
		if (level >= RealisticCarSettings.SOUND_LOUD) return "louder";
		if (level >= RealisticCarSettings.SOUND_NORMAL) return "normal";
		return "quieter";
	}

	private static float parseSpeedBps(String input) {
		float bps;
		try {
			var parts = input.split("/", -1);
			if (parts.length > 2) throw new IllegalStateException(
				"Expected [distance]/[time], e.g. 12km/h"
			);
			if (parts.length == 2) {
				var meters = DistanceUnits.parse(parts[0], "m", 0.01f);
				var ticks = TimeUnits.parse(parts[1]);
				if (ticks <= 0) throw new IllegalStateException(
					"Time must be greater than zero"
				);
				bps = (meters * 20f) / ticks;
			} else {
				// a plain distance is still meters per second
				bps = DistanceUnits.parse(input, "m", 0.01f);
			}
		} catch (IllegalStateException e) {
			throw new IllegalStateException(
				"Expected a speed, e.g. 200km/h",
				e
			);
		}
		if (
			bps < RealisticCarSettings.MIN_LIMIT_BPS
		) throw new IllegalStateException(
			"Speeds must be at least " +
				RealisticCarSettings.formatSpeed(
					RealisticCarSettings.MIN_LIMIT_BPS
				)
		);
		if (
			bps > RealisticCarSettings.MAX_SPEED_BPS
		) throw new IllegalStateException("Cars don't go that fast!");
		return bps;
	}

	private static <E extends Enum<E>> CompletableFuture<Suggestions> suggestEnum(
		Class<E> type,
		SuggestionsBuilder builder
	) {
		for (var value : type.getEnumConstants())
			builder.suggest(value.name().toLowerCase(Locale.ROOT));
		return builder.buildFuture();
	}

	private static <E extends Enum<E>> E parseEnum(
		Class<E> type,
		String input,
		String label
	) {
		try {
			return Enum.valueOf(
				type,
				input.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]+", "_")
			);
		} catch (IllegalArgumentException e) {
			var allowed = new StringBuilder();
			for (var value : type.getEnumConstants()) {
				if (allowed.length() > 0) allowed.append(", ");
				allowed.append(value.name());
			}
			throw new IllegalStateException(
				"Unknown " + label + ", expected one of: " + allowed
			);
		}
	}
}
