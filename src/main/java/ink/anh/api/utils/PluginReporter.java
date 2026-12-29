package ink.anh.api.utils;

import ink.anh.api.AnhyLibAPI;
import org.bukkit.plugin.Plugin;

/** Existing entry point for plugins using LibraryManager or explicit registration. */
public class PluginReporter {
    private final Plugin plugin;

    public PluginReporter(Plugin plugin) {
        this.plugin = plugin;
    }

    public void reportPluginName() {
        AnhyLibAPI library = AnhyLibAPI.getInstance();
        if (library != null) library.registerForMonitoring(plugin);
    }
}
