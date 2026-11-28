package dev.tizu.boykisserutils.tweaks;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.tizu.boykisserutils.ThisPlugin;
import dev.tizu.boykisserutils.tweaks.realisticcar.RealisticCarTweak;
import dev.tizu.boykisserutils.util.DistanceUnits;
import dev.tizu.boykisserutils.util.TimeUnits;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.Random;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.inventory.ItemStack;

public class CarTweak implements Listener {

	private static final Random RANDOM = new Random();

	public static final LiteralArgumentBuilder<CommandSourceStack> COMMAND =
		Commands.literal("car")
			.then(
				Commands.argument(
					"speed",
					StringArgumentType.greedyString()
				).executes(context ->
					spawnCar(
						context.getSource().getExecutor(),
						context.getArgument("speed", String.class)
					)
				)
			)
			.executes(
				context -> spawnCar(context.getSource().getExecutor(), 14) // 50km/h
			);

	private static int spawnCar(Entity executor, float bps) {
		if (bps <= 1) {
			executor.sendMessage(
				Component.text("Cars move forwards.", NamedTextColor.RED)
			);
			return Command.SINGLE_SUCCESS;
		} else if (bps > 343) {
			executor.sendMessage(
				Component.text("Cars don't go that fast!", NamedTextColor.RED)
			);
			return Command.SINGLE_SUCCESS;
		}

		if (!(executor instanceof Player player)) return Command.SINGLE_SUCCESS;

		player
			.getWorld()
			.spawnEntity(
				player.getLocation(),
				EntityType.HORSE,
				SpawnReason.COMMAND,
				e -> {
					var horse = (Horse) e;

					customizeHorse(horse, player);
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
						.setBaseValue(2.2); // ~20b
					horse.getAttribute(Attribute.STEP_HEIGHT).setBaseValue(2);
					horse
						.getAttribute(Attribute.MOVEMENT_SPEED)
						.setBaseValue(bps / 42.16f);
					horse.getAttribute(Attribute.MAX_HEALTH).setBaseValue(1024);
					horse.setHealth(1024);

					horse.addScoreboardTag("bku__car");
					horse.addScoreboardTag("bku_kill_on_dismount");
					horse.setTamed(true);
					horse.setInvulnerable(true);
					horse.addPassenger(player);
				}
			);

		if (RANDOM.nextInt(8) == 0) {
			player.sendMessage(
				Component.text("Would you like to try a ")
					.append(
						Component.text("fancier car").color(NamedTextColor.BLUE)
					)
					.append(Component.text("?"))
					.clickEvent(ClickEvent.suggestCommand("/realisticcar"))
			);
		}

		return Command.SINGLE_SUCCESS;
	}

	/** Parses a speed as [distance]/[time], e.g. 12km/h or 3km2lns/1m20s. */
	private static int spawnCar(Entity executor, String str) {
		try {
			var parts = str.split("/", -1);
			if (parts.length > 2) throw new IllegalStateException(
				"Expected [distance]/[time], e.g. 12km/h"
			);

			float bps;
			if (parts.length == 2) {
				var meters = DistanceUnits.parse(parts[0], "m", 0.01f);
				var ticks = TimeUnits.parse(parts[1]);
				if (ticks <= 0) throw new IllegalStateException(
					"Time must be greater than zero"
				);
				bps = (meters * 20f) / ticks;
			} else {
				// a plain distance is still meters per second
				bps = DistanceUnits.parse(str, "m", 0.01f);
			}
			return spawnCar(executor, bps);
		} catch (IllegalStateException e) {
			executor.sendMessage(
				Component.text(e.getMessage(), NamedTextColor.RED)
			);
			return Command.SINGLE_SUCCESS;
		}
	}

	private static void customizeHorse(Horse horse, Player player) {
		var colors = Horse.Color.values();
		var styles = Horse.Style.values();
		var hash = player.getUniqueId().hashCode();
		horse.setColor(colors[Math.floorMod(hash, colors.length)]);
		horse.setStyle(styles[Math.floorMod(hash, styles.length)]);
	}

	@EventHandler(ignoreCancelled = true)
	public static void onDismount(EntityDismountEvent event) {
		var entity = event.getDismounted();
		// 1 here, as the count seems to only update after the dismount
		if (
			entity.getPassengers().size() > 1 ||
			!entity.getScoreboardTags().contains("bku_kill_on_dismount") ||
			!RealisticCarTweak.canDismount(entity)
		) return;

		Bukkit.getScheduler().runTask(ThisPlugin.instance, () -> {
			entity.remove();
			ThisPlugin.instance
				.getLogger()
				.info(
					entity.getName() +
						" (" +
						entity.getUniqueId().toString() +
						") has been killed: had bku_kill_on_dismount " +
						"tag equipped"
				);
		});
	}
}
