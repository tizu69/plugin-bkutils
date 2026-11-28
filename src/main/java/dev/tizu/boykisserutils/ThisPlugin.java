package dev.tizu.boykisserutils;

import dev.tizu.boykisserutils.tweaks.CarTweak;
import dev.tizu.boykisserutils.tweaks.CommandBlockTweak;
import dev.tizu.boykisserutils.tweaks.PingTweak;
import dev.tizu.boykisserutils.tweaks.realisticcar.RealisticCarCommand;
import dev.tizu.boykisserutils.tweaks.realisticcar.RealisticCarTweak;
import dev.tizu.boykisserutils.tweaks.ResizeTweak;
import dev.tizu.boykisserutils.tweaks.ShiftPlaceTweak;
import dev.tizu.boykisserutils.tweaks.TimerTweak;
import dev.tizu.boykisserutils.tweaks.TrowelTweak;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

public class ThisPlugin extends JavaPlugin implements Listener {

	public static ThisPlugin instance;

	@Override
	public void onEnable() {
		instance = this;
		Bukkit.getPluginManager().registerEvents(new CarTweak(), this);
		Bukkit.getPluginManager().registerEvents(new CommandBlockTweak(), this);
		Bukkit.getPluginManager().registerEvents(new ShiftPlaceTweak(), this);
		Bukkit.getPluginManager().registerEvents(new TrowelTweak(), this);
		Bukkit.getPluginManager().registerEvents(new RealisticCarTweak(), this);
		RealisticCarTweak.startTicker();
		this.getLifecycleManager().registerEventHandler(
			LifecycleEvents.COMMANDS,
			commands -> {
				commands.registrar().register(CarTweak.COMMAND.build());
				commands.registrar().register(
					RealisticCarCommand.COMMAND.build()
				);
				commands.registrar().register(PingTweak.COMMAND.build());
				commands.registrar().register(ResizeTweak.COMMAND.build());
				commands.registrar().register(TimerTweak.COMMAND.build());
			}
		);
	}

	@Override
	public void onDisable() {
		RealisticCarTweak.stopTicker();
	}
}
