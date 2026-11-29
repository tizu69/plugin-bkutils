package dev.tizu.boykisserutils.tweaks.realisticcar;

import dev.tizu.boykisserutils.ThisPlugin;
import io.papermc.paper.event.entity.EntityMoveEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

public final class RealisticCarTweak implements Listener {

	private static final String TAG = "bku_acceleration";
	private static final NamespacedKey TOP_SPEED_KEY = new NamespacedKey(
		"boykisserutils",
		"acceleration_top_speed"
	);
	private static final NamespacedKey SPEED_LIMIT_KEY = new NamespacedKey(
		"boykisserutils",
		"acceleration_speed_limit"
	);

	private static final float LIMIT_STEP_BPS = 10f / 3.6f;
	private static final int CLAMP_REPEAT_TICKS = 2;
	private static final float CRUISE_MIN_BPS = 0.1f;
	private static final float ACCEL_MIN_STEP = 0.005f;
	private static final float GRAVITY = 0.08f;
	private static final int REVERSE_PAUSE_TICKS = 5;
	static final float JUMP_IMPULSE = 1.15f;

	private static final float CHIME_VOLUME = 0.35f;
	private static final float MOTOR_VOLUME = 0.2f;
	private static final int MOTOR_BURST_TICKS = 8;
	private static final int MOTOR_BURST_PERIOD = 60;
	private static final float MOTOR_BURST_PITCH_RISE = 0.18f;
	private static final float ROAD_VOLUME = 0.2f;
	private static final float BRAKE_MIN_BPS = 1f / 3.6f;
	private static final int BRAKE_SOUND_INTERVAL = 2;
	private static final float BRAKE_VOLUME = 0.4f;
	private static final float CRASH_VOLUME = 0.6f;

	private static final float CRASH_MIN_BPS = 10f / 3.6f;
	private static final float CRASH_MOVE_RATIO = 0.25f;
	private static final int CRASH_STUCK_TICKS = 5;
	private static final float CRASH_DAMAGE_PER_BPS = 0.25f;
	private static final float CRASH_MAX_DAMAGE = 8f;
	private static final int STRAIGHT_FACING_REFRESH = 5;

	private static final Particle.DustOptions COAST_DUST =
		new Particle.DustOptions(Color.LIME, 2f);
	private static final Particle.DustOptions BRAKE_DUST =
		new Particle.DustOptions(Color.RED, 2f);

	private static final Map<UUID, CarState> cars = new HashMap<>();
	private static BukkitTask task;

	public RealisticCarTweak() {}

	public static void startTicker() {
		if (task != null) return;
		for (var world : Bukkit.getWorlds())
			for (var entity : world.getEntities())
				if (entity.getScoreboardTags().contains(TAG)) register(
					entity,
					-1,
					-1,
					null
				);
		task = Bukkit.getScheduler().runTaskTimer(
			ThisPlugin.instance,
			RealisticCarTweak::tick,
			0L,
			1L
		);
	}

	public static void stopTicker() {
		if (task != null) task.cancel();
		task = null;
		for (var state : cars.values()) state.vehicle.setSilent(false);
		cars.clear();
	}

	public static void applyTo(
		Entity entity,
		float maxBps,
		float limitBps,
		RealisticCarSettings.HandlingKind handlingKind
	) {
		entity.addScoreboardTag(TAG);
		register(entity, maxBps, limitBps, handlingKind);
	}

	public static boolean canDismount(Entity vehicle) {
		var state = cars.get(vehicle.getUniqueId());
		return (
			state == null ||
			state.totaled ||
			(!state.cruiseActive && Math.abs(state.currentBps) * 3.6f < 5f)
		);
	}

	static CarState findCar(Player player) {
		for (var state : cars.values())
			if (player.equals(riderOf(state.vehicle))) return state;
		return null;
	}

	static void setLimit(CarState state, Player rider, float bps) {
		bps = Math.max(
			RealisticCarSettings.MIN_LIMIT_BPS,
			Math.min(bps, state.topBps)
		);
		if (rider != null) bps = Math.min(
			bps,
			RealisticCarSettings.maxBps(rider)
		);
		if (Math.abs(bps - state.limitBps) < 1e-4f) return;
		state.limitBps = bps;
		state.vehicle
			.getPersistentDataContainer()
			.set(SPEED_LIMIT_KEY, PersistentDataType.FLOAT, bps);
		if (rider != null) RealisticCarSettings.limitBps(rider, bps);
	}

	static void setTopSpeed(CarState state, float bps) {
		state.topBps = bps;
		state.vehicle
			.getPersistentDataContainer()
			.set(TOP_SPEED_KEY, PersistentDataType.FLOAT, bps);
		state.currentBps = clamp(state.currentBps, -bps, bps);
		state.cruiseBps = clamp(state.cruiseBps, -bps, bps);
	}

	static void setHandling(
		CarState state,
		RealisticCarSettings.HandlingKind kind
	) {
		state.handlingKind = kind;
		state.handling = kind.handling;
		state.vehicle
			.getPersistentDataContainer()
			.set(
				RealisticCarSettings.HANDLING_KEY,
				PersistentDataType.STRING,
				kind.name()
			);
	}

	private static void register(
		Entity entity,
		float maxBps,
		float limitBps,
		RealisticCarSettings.HandlingKind handlingKind
	) {
		if (!(entity instanceof LivingEntity living)) return;
		var speedAttr = living.getAttribute(Attribute.MOVEMENT_SPEED);
		if (speedAttr == null) return;

		var data = living.getPersistentDataContainer();
		var rider = riderOf(living);

		if (maxBps < 0) maxBps = getFloat(
			data,
			TOP_SPEED_KEY,
			RealisticCarSettings.DEFAULT_MAX_BPS
		);
		maxBps = clamp(
			maxBps,
			RealisticCarSettings.MIN_LIMIT_BPS,
			RealisticCarSettings.MAX_SPEED_BPS
		);
		if (rider != null) maxBps = Math.min(
			maxBps,
			RealisticCarSettings.maxBps(rider)
		);

		if (limitBps < 0) {
			var stored = data.get(SPEED_LIMIT_KEY, PersistentDataType.FLOAT);
			limitBps =
				stored != null
					? stored
					: rider != null
						? RealisticCarSettings.limitBps(rider)
						: maxBps;
		}
		limitBps = clamp(limitBps, RealisticCarSettings.MIN_LIMIT_BPS, maxBps);

		if (handlingKind == null) handlingKind = readHandling(data, rider);

		var jumpAttr = living.getAttribute(Attribute.JUMP_STRENGTH);
		data.set(TOP_SPEED_KEY, PersistentDataType.FLOAT, maxBps);
		data.set(SPEED_LIMIT_KEY, PersistentDataType.FLOAT, limitBps);
		data.set(
			RealisticCarSettings.HANDLING_KEY,
			PersistentDataType.STRING,
			handlingKind.name()
		);
		speedAttr.setBaseValue(0);
		living.setGravity(false);
		living.setSilent(true);

		cars.put(
			living.getUniqueId(),
			new CarState(
				living,
				maxBps,
				limitBps,
				handlingKind,
				handlingKind.handling,
				jumpAttr != null ? (float) jumpAttr.getBaseValue() : 1f,
				living.getYaw()
			)
		);
	}

	private static RealisticCarSettings.HandlingKind readHandling(
		org.bukkit.persistence.PersistentDataContainer data,
		Player rider
	) {
		var stored = data.get(
			RealisticCarSettings.HANDLING_KEY,
			PersistentDataType.STRING
		);
		if (stored != null) {
			try {
				return RealisticCarSettings.HandlingKind.valueOf(stored);
			} catch (IllegalArgumentException ignored) {}
		}
		return rider != null
			? RealisticCarSettings.handlingKind(rider)
			: RealisticCarSettings.HandlingKind.REAL;
	}

	private static void tick() {
		var it = cars.values().iterator();
		while (it.hasNext()) {
			var state = it.next();
			state.ticks++;
			var vehicle = state.vehicle;
			if (
				!vehicle.isValid() || !vehicle.getScoreboardTags().contains(TAG)
			) {
				it.remove();
				continue;
			}

			var rider = riderOf(vehicle);
			var velocity = vehicle.getVelocity();
			var location = vehicle.getLocation();
			var lastLocation = state.lastLocation;
			state.lastLocation = location;

			if (state.totaled) {
				tickTotaled(state, vehicle, rider);
				continue;
			}

			var in = readInput(state, rider);
			if (
				checkCrash(state, rider, location, lastLocation, in.braking)
			) continue;
			applyPhysics(state, vehicle, rider, velocity, location, in);
			sendHud(state, rider);
		}
	}

	private static void tickTotaled(
		CarState state,
		Entity vehicle,
		Player rider
	) {
		var y = state.vertical - GRAVITY;
		if (vehicle.isOnGround() && y < -GRAVITY) y = -GRAVITY;
		state.vertical = y;
		vehicle.setVelocity(new Vector(0, y, 0));
		if (rider != null) rider.sendActionBar(
			Component.text("Totaled!", NamedTextColor.RED)
		);
	}

	private static Input readInput(CarState state, Player rider) {
		var in = new Input();
		if (rider == null) return in;
		var input = rider.getCurrentInput();
		var forwardDown = input.isForward();
		var backwardDown = input.isBackward();
		var ctrlDown = input.isSprint();
		var forwardTapped = forwardDown && !state.forwardHeld;
		var backwardTapped = backwardDown && !state.backwardHeld;
		var shiftTapped = input.isSneak() && !state.sneakHeld;
		state.sneakHeld = input.isSneak();

		if (shiftTapped) toggleCruise(state, rider);
		else if (state.cruiseActive && (forwardTapped || backwardTapped)) {
			state.cruiseActive = false;
			chime(rider, Sound.BLOCK_NOTE_BLOCK_PLING, 1.19f, 0.94f);
		}

		if (ctrlDown) {
			applyLimitInput(state, rider, forwardDown, backwardDown);
		} else {
			if (forwardDown) in.direction = 1;
			else if (backwardDown) in.direction = -1;
			state.forwardRepeatTicks = CLAMP_REPEAT_TICKS;
			state.backwardRepeatTicks = CLAMP_REPEAT_TICKS;
		}

		state.forwardHeld = forwardDown;
		state.backwardHeld = backwardDown;
		if (input.isLeft()) in.steer = -1;
		else if (input.isRight()) in.steer = 1;
		in.jump = input.isJump() && !state.jumpHeld;
		state.jumpHeld = input.isJump();
		in.braking = in.direction != 0 && in.direction * state.currentBps < 0f;
		return in;
	}

	private static void toggleCruise(CarState state, Player rider) {
		if (state.cruiseActive) {
			state.cruiseActive = false;
			chime(rider, Sound.BLOCK_NOTE_BLOCK_PLING, 1.19f, 0.94f);
		} else if (Math.abs(state.currentBps) > CRUISE_MIN_BPS) {
			state.cruiseBps = state.currentBps;
			state.cruiseActive = true;
			state.directionPauseTicks = 0;
			chime(rider, Sound.BLOCK_NOTE_BLOCK_PLING, 0.71f, 0.94f, 1.19f);
		}
	}

	private static void applyLimitInput(
		CarState state,
		Player rider,
		boolean forwardDown,
		boolean backwardDown
	) {
		if (forwardDown) {
			if (!state.forwardHeld || --state.forwardRepeatTicks <= 0) {
				setLimit(state, rider, state.limitBps + LIMIT_STEP_BPS);
				state.forwardRepeatTicks = CLAMP_REPEAT_TICKS;
			}
		} else state.forwardRepeatTicks = CLAMP_REPEAT_TICKS;
		if (backwardDown) {
			if (!state.backwardHeld || --state.backwardRepeatTicks <= 0) {
				setLimit(state, rider, state.limitBps - LIMIT_STEP_BPS);
				state.backwardRepeatTicks = CLAMP_REPEAT_TICKS;
			}
		} else state.backwardRepeatTicks = CLAMP_REPEAT_TICKS;
	}

	private static boolean checkCrash(
		CarState state,
		Player rider,
		Location location,
		Location lastLocation,
		boolean braking
	) {
		var intendedX = state.lastMoveX;
		var intendedZ = state.lastMoveZ;
		var intendedMove = Math.hypot(intendedX, intendedZ);
		if (
			braking ||
			intendedMove <= CRASH_MIN_BPS / 20f ||
			lastLocation == null ||
			!lastLocation.getWorld().equals(location.getWorld())
		) {
			state.stuckTicks = 0;
			return false;
		}
		var dx = location.getX() - lastLocation.getX();
		var dz = location.getZ() - lastLocation.getZ();
		var along = (dx * intendedX + dz * intendedZ) / intendedMove;
		if (along >= intendedMove * CRASH_MOVE_RATIO) {
			state.stuckTicks = 0;
			return false;
		}
		if (
			++state.stuckTicks >= CRASH_STUCK_TICKS &&
			(rider == null || RealisticCarSettings.crashes(rider))
		) {
			crash(state, rider, Math.abs(state.currentBps));
			return true;
		}
		return false;
	}

	private static void applyPhysics(
		CarState state,
		Entity vehicle,
		Player rider,
		Vector velocity,
		Location location,
		Input in
	) {
		var h = state.handling;
		var speedRatio = Math.min(
			1f,
			Math.abs(state.currentBps) / state.limitBps
		);
		var cornerFactor =
			1f - h.cornerSlowdown() * Math.abs(state.steer) * speedRatio;
		var brakingToReverse =
			in.direction != 0 &&
			state.directionPauseTicks == 0 &&
			in.direction * state.currentBps < 0f;
		var overLimit = Math.abs(state.currentBps) > state.limitBps;
		var paused = state.directionPauseTicks > 0;
		var previousBps = Math.abs(state.currentBps);

		var target = 0f;
		if (state.cruiseActive) target = clamp(
			state.cruiseBps,
			-state.limitBps * h.reverseFactor(),
			state.limitBps
		);
		else if (!paused && !brakingToReverse) target =
			(in.direction > 0
				? state.limitBps
				: in.direction < 0
					? -state.limitBps * h.reverseFactor()
					: 0f) * cornerFactor;
		var slowingToTarget =
			!state.cruiseActive &&
			in.direction != 0 &&
			state.currentBps * target >= 0f &&
			Math.abs(state.currentBps) > Math.abs(target) + 1e-4f;

		float step;
		if (paused) {
			step = 0f;
			state.directionPauseTicks--;
		} else if (brakingToReverse || overLimit || slowingToTarget) step =
			h.brakeBase() + Math.abs(state.currentBps) * h.brakeGrowth();
		else if (in.direction == 0 && !state.cruiseActive) step =
			Math.abs(state.currentBps) * (1f - h.coastRetention()) +
			h.coastFriction();
		else step = Math.max(
			ACCEL_MIN_STEP,
			h.accelBase() - h.accelDrag() * speedRatio * speedRatio
		);

		if (
			state.cruiseActive && !paused && !brakingToReverse && !overLimit
		) state.currentBps = target;
		else state.currentBps = moveToward(state.currentBps, target, step);
		if (
			brakingToReverse && state.currentBps == 0f
		) state.directionPauseTicks = REVERSE_PAUSE_TICKS;

		speedRatio = Math.min(1f, Math.abs(state.currentBps) / state.limitBps);
		var accelerating = Math.abs(state.currentBps) > previousBps + 1e-4f;
		if (rider != null) playDrivingSounds(
			state,
			rider,
			in.direction,
			in.braking,
			accelerating,
			RealisticCarSettings.sounds(rider)
		);

		state.steer += (in.steer - state.steer) * h.steerSmoothing();
		var travelSign = state.currentBps >= 0f ? 1f : -1f;
		var steerRate = (float) Math.toDegrees(
			Math.abs(state.currentBps) / 20f / h.turnRadius(state.currentBps)
		);
		var prevYaw = state.yaw;
		state.yaw = Location.normalizeYaw(
			state.yaw +
				state.steer * Math.abs(state.steer) * steerRate * travelSign
		);
		var turning =
			Math.abs(Location.normalizeYaw(state.yaw - prevYaw)) > 0.01f;

		vehicle.setRotation(state.yaw, vehicle.getPitch());
		if (
			rider != null &&
			(turning || state.ticks % STRAIGHT_FACING_REFRESH == 0)
		) rider.setRotation(state.yaw, rider.getPitch());

		var yawRad = Math.toRadians(state.yaw);
		var forwardX = -Math.sin(yawRad) * travelSign;
		var forwardZ = Math.cos(yawRad) * travelSign;
		if (rider != null && RealisticCarSettings.debug(rider)) showStopMarkers(
			state,
			location,
			yawRad
		);

		var speed = Math.hypot(velocity.getX(), velocity.getZ());
		double headingX = forwardX,
			headingZ = forwardZ;
		if (speed > 1e-5) {
			var velX = velocity.getX() / speed;
			var velZ = velocity.getZ() / speed;
			var grip =
				velX * forwardX + velZ * forwardZ < 0
					? h.reverseGrip()
					: h.gripSlow() + (h.gripFast() - h.gripSlow()) * speedRatio;
			headingX = velX * (1 - grip) + forwardX * grip;
			headingZ = velZ * (1 - grip) + forwardZ * grip;
			var norm = Math.hypot(headingX, headingZ);
			if (norm > 1e-5) {
				headingX /= norm;
				headingZ /= norm;
			} else {
				headingX = forwardX;
				headingZ = forwardZ;
			}
		}

		var speedPerTick = Math.abs(state.currentBps) / 20f;
		if (
			in.jump &&
			(vehicle.isOnGround() || Math.abs(velocity.getY()) < 0.25f)
		) state.vertical = state.jumpImpulse;
		else {
			state.vertical -= GRAVITY;
			if (
				vehicle.isOnGround() && state.vertical < -GRAVITY
			) state.vertical = -GRAVITY;
		}
		vehicle.setVelocity(
			new Vector(
				headingX * speedPerTick,
				state.vertical,
				headingZ * speedPerTick
			)
		);
		state.lastMoveX = (float) (headingX * speedPerTick);
		state.lastMoveZ = (float) (headingZ * speedPerTick);
	}

	private static void sendHud(CarState state, Player rider) {
		if (rider == null) return;
		var speed = Math.abs(state.currentBps);
		var limitRatio = state.limitBps / state.topBps;
		if (
			state.currentBps < -0.1f && (state.ticks / 10) % 2 == 0
		) limitRatio *= state.handling.reverseFactor();
		var bar = speedBar(Math.min(1f, speed / state.topBps), limitRatio);
		var mid = state.cruiseActive
			? Component.text(" cruise ", NamedTextColor.GREEN)
			: Component.text(
					" / " + Math.round(state.limitBps * 3.6f) + " km/h ",
					NamedTextColor.GRAY
				);
		rider.sendActionBar(
			Component.text(
				Math.round(speed * 3.6f) + " km/h",
				NamedTextColor.GREEN
			)
				.append(mid)
				.append(bar)
		);
	}

	private static Component speedBar(float ratio, float limitRatio) {
		var filled = Math.round(clamp(ratio, 0f, 1f) * 20);
		var enabled = Math.round(clamp(limitRatio, 0f, 1f) * 20);
		var color =
			ratio < 0.6f
				? NamedTextColor.GREEN
				: ratio < 0.85f
					? NamedTextColor.YELLOW
					: NamedTextColor.RED;
		var bar = Component.text("[", NamedTextColor.GRAY);
		for (var i = 0; i < 20; i++) bar = bar.append(
			Component.text(
				"|",
				i < filled
					? color
					: i < enabled
						? NamedTextColor.GRAY
						: NamedTextColor.DARK_GRAY
			)
		);
		return bar.append(Component.text("]", NamedTextColor.GRAY));
	}

	@EventHandler
	public void onVehicleMove(EntityMoveEvent event) {
		var state = cars.get(event.getEntity().getUniqueId());
		if (state != null) event.getTo().setYaw(state.yaw);
	}

	@EventHandler(ignoreCancelled = true)
	public void onDismount(EntityDismountEvent event) {
		var vehicle = event.getDismounted();
		if (!canDismount(vehicle)) event.setCancelled(true);
	}

	private static void playDrivingSounds(
		CarState state,
		Player rider,
		int direction,
		boolean braking,
		boolean accelerating,
		float level
	) {
		if (level <= RealisticCarSettings.SOUND_OFF) {
			stopMotor(state, rider);
			return;
		}
		var loc = state.vehicle.getLocation();
		var bps = Math.abs(state.currentBps);
		var pitch = 0.5f + Math.min(1f, bps / state.topBps);
		var paused = state.directionPauseTicks > 0;
		var motorOn =
			(direction != 0 || state.cruiseActive) && !paused && !braking;

		if (motorOn && accelerating) {
			play(
				loc,
				Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO,
				MOTOR_VOLUME * level,
				pitch
			);
			state.motorSoundPlaying = true;
		} else if (motorOn) {
			var burstTick = state.ticks % MOTOR_BURST_PERIOD;
			if (burstTick < MOTOR_BURST_TICKS) {
				play(
					loc,
					Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO,
					MOTOR_VOLUME * level,
					pitch +
						(MOTOR_BURST_PITCH_RISE * burstTick) /
							(MOTOR_BURST_TICKS - 1)
				);
				state.motorSoundPlaying = true;
			} else stopMotor(state, rider);
		} else stopMotor(state, rider);

		if (
			!paused &&
			braking &&
			bps >= BRAKE_MIN_BPS &&
			state.ticks % BRAKE_SOUND_INTERVAL == 0
		) play(
			loc,
			Sound.BLOCK_GRINDSTONE_USE,
			BRAKE_VOLUME * level,
			1.2f + pitch * 0.5f
		);
		if (bps != 0) play(
			loc,
			Sound.BLOCK_NOTE_BLOCK_BASS,
			ROAD_VOLUME * level,
			pitch
		);
	}

	private static void stopMotor(CarState state, Player rider) {
		if (state.motorSoundPlaying && rider != null) rider.stopSound(
			Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO
		);
		state.motorSoundPlaying = false;
	}

	private static void chime(Player rider, Sound sound, float... pitches) {
		if (rider == null) return;
		for (var i = 0; i < pitches.length; i++) {
			var pitch = pitches[i];
			Bukkit.getScheduler().runTaskLater(
				ThisPlugin.instance,
				() -> play(rider.getLocation(), sound, CHIME_VOLUME, pitch),
				2L * i
			);
		}
	}

	private static void play(
		Location location,
		Sound sound,
		float volume,
		float pitch
	) {
		var world = location.getWorld();
		if (world == null) return;
		world.playSound(
			location,
			sound,
			Math.max(0f, Math.min(1f, volume)),
			pitch
		);
	}

	private static void crash(CarState state, Player rider, float impactBps) {
		var vehicle = state.vehicle;
		var loc = vehicle.getLocation().add(0, 1, 0);
		var world = vehicle.getWorld();
		world.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 1);
		world.spawnParticle(Particle.EXPLOSION, loc, 1);
		world.spawnParticle(Particle.CLOUD, loc, 16, 0.6, 0.5, 0.6, 0.05);
		world.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, CRASH_VOLUME, 0.8f);

		state.totaled = true;
		state.cruiseActive = false;
		state.motorSoundPlaying = false;
		state.currentBps = 0f;
		state.cruiseBps = 0f;
		state.steer = 0f;
		state.vertical = 0f;
		state.directionPauseTicks = 0;
		state.stuckTicks = 0;
		state.lastMoveX = 0f;
		state.lastMoveZ = 0f;
		vehicle.setVelocity(new Vector(0, 0, 0));

		if (rider != null) {
			rider.stopSound(Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO);
			var damage = Math.min(
				CRASH_MAX_DAMAGE,
				1f + (impactBps - CRASH_MIN_BPS) * CRASH_DAMAGE_PER_BPS
			);
			damage = Math.min(
				damage,
				Math.max(0f, (float) rider.getHealth() - 1f)
			);
			if (damage > 0f) rider.damage(damage);
			rider.sendActionBar(Component.text("Totaled!", NamedTextColor.RED));
		}
	}

	private static void showStopMarkers(
		CarState state,
		Location location,
		double yaw
	) {
		var world = location.getWorld();
		var speed = Math.abs(state.currentBps);
		if (world == null || speed <= CRUISE_MIN_BPS) return;
		var fx = -Math.sin(yaw);
		var fz = Math.cos(yaw);
		spawnDust(
			world,
			location,
			fx,
			fz,
			stopDistance(speed, false, state.handling),
			COAST_DUST
		);
		spawnDust(
			world,
			location,
			fx,
			fz,
			stopDistance(speed, true, state.handling),
			BRAKE_DUST
		);
	}

	private static void spawnDust(
		org.bukkit.World world,
		Location loc,
		double fx,
		double fz,
		double dist,
		Particle.DustOptions dust
	) {
		world.spawnParticle(
			Particle.DUST,
			loc.clone().add(fx * dist, 0.1, fz * dist),
			1,
			0,
			0,
			0,
			0,
			dust,
			true
		);
	}

	private static double stopDistance(
		float bps,
		boolean braking,
		RealisticCarSettings.Handling h
	) {
		var speed = Math.abs(bps);
		var distance = 0d;
		while (speed > 0f && distance < 1024) {
			var step = braking
				? h.brakeBase() + speed * h.brakeGrowth()
				: speed * (1f - h.coastRetention()) + h.coastFriction();
			speed = Math.max(0f, speed - step);
			distance += speed / 20f;
		}
		return distance;
	}

	private static Player riderOf(Entity vehicle) {
		for (var passenger : vehicle.getPassengers())
			if (passenger instanceof Player player) return player;
		return null;
	}

	private static float moveToward(float current, float target, float step) {
		if (current < target) return Math.min(current + step, target);
		if (current > target) return Math.max(current - step, target);
		return current;
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	private static float getFloat(
		org.bukkit.persistence.PersistentDataContainer data,
		NamespacedKey key,
		float def
	) {
		var stored = data.get(key, PersistentDataType.FLOAT);
		return stored != null ? stored : def;
	}

	private static final class Input {

		int direction;
		int steer;
		boolean jump;
		boolean braking;
	}

	static final class CarState {

		final Entity vehicle;
		float topBps;
		float limitBps;
		RealisticCarSettings.HandlingKind handlingKind;
		RealisticCarSettings.Handling handling;
		final float jumpImpulse;
		float currentBps;
		float cruiseBps;
		float steer;
		float yaw;
		float vertical;
		float lastMoveX;
		float lastMoveZ;
		Location lastLocation;
		boolean jumpHeld;
		boolean sneakHeld;
		boolean cruiseActive;
		boolean motorSoundPlaying;
		boolean totaled;
		boolean forwardHeld;
		boolean backwardHeld;
		int forwardRepeatTicks = CLAMP_REPEAT_TICKS;
		int backwardRepeatTicks = CLAMP_REPEAT_TICKS;
		int directionPauseTicks;
		int stuckTicks;
		int ticks;

		CarState(
			Entity vehicle,
			float topBps,
			float limitBps,
			RealisticCarSettings.HandlingKind handlingKind,
			RealisticCarSettings.Handling handling,
			float jumpImpulse,
			float yaw
		) {
			this.vehicle = vehicle;
			this.topBps = topBps;
			this.limitBps = limitBps;
			this.handlingKind = handlingKind;
			this.handling = handling;
			this.jumpImpulse = jumpImpulse;
			this.yaw = yaw;
		}
	}
}
