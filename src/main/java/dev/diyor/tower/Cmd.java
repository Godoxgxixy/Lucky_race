package dev.diyor.tower;

import java.util.Locale;
import net.minecraft.server.MinecraftServer;

/**
 * Эффекты, звуки и сообщения идут через обычные команды Minecraft:
 * они меняются между версиями намного реже, чем внутренний код игры.
 */
final class Cmd {
	private final MinecraftServer server;

	Cmd(MinecraftServer server) {
		this.server = server;
	}

	/** Проверка команд во время автотеста. */
	static java.util.function.BiConsumer<MinecraftServer, String> spy;

	void run(String format, Object... args) {
		String command = args.length == 0 ? format : String.format(Locale.ROOT, format, args);
		if (spy != null) spy.accept(server, command);
		server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
	}

	static String quote(String text) {
		return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	void tell(String name, String color, String text) {
		run("tellraw %s {\"text\":%s,\"color\":\"%s\"}", name, quote(text), color);
	}

	void bar(String name, String text) {
		run("title %s actionbar {\"text\":%s}", name, quote(text));
	}

	void title(String name, String color, String text, String sub) {
		run("title %s times 5 30 10", name);
		run("title %s subtitle {\"text\":%s}", name, quote(sub));
		run("title %s title {\"text\":%s,\"color\":\"%s\"}", name, quote(text), color);
	}

	void sound(String name, String sound, double pitch) {
		run("execute at %s run playsound minecraft:%s master @a[distance=..24] ~ ~ ~ 1 %.2f", name, sound, pitch);
	}

	void effect(String name, String effect, int seconds, int level) {
		run("effect give %s minecraft:%s %d %d", name, effect, seconds, level);
	}

	void tp(String name, double x, double y, double z, float yaw, float pitch) {
		run("execute in minecraft:overworld run tp %s %.3f %.3f %.3f %.2f %.2f", name, x, y, z, yaw, pitch);
	}
}
