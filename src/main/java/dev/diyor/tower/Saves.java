package dev.diyor.tower;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

/** Вещи и место игрока лежат в файле мира, поэтому не пропадут даже при вылете сервера. */
final class Saves {
	private final MinecraftServer server;
	private final Path dir;

	Saves(MinecraftServer server) {
		this.server = server;
		this.dir = server.getWorldPath(LevelResource.ROOT).resolve("trialtower");
	}

	private Path file(UUID id) {
		return dir.resolve(id + ".nbt");
	}

	boolean has(ServerPlayer player) {
		return Files.exists(file(player.getUUID()));
	}

	void save(ServerPlayer player) throws IOException {
		Inventory inventory = player.getInventory();
		List<ItemStack> items = new ArrayList<>();
		for (int i = 0; i < inventory.getContainerSize(); i++) items.add(inventory.getItem(i).copy());
		var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
		Tag encoded = ItemStack.OPTIONAL_CODEC.listOf().encodeStart(ops, items).getOrThrow();

		CompoundTag tag = new CompoundTag();
		tag.put("items", encoded);
		tag.putDouble("x", player.getX());
		tag.putDouble("y", player.getY());
		tag.putDouble("z", player.getZ());
		tag.putFloat("yaw", player.getYRot());
		tag.putFloat("pitch", player.getXRot());
		tag.putFloat("health", player.getHealth());
		tag.putString("dimension", player.level().dimension().identifier().toString());
		tag.putString("mode", player.gameMode.getGameModeForPlayer().getName());
		Files.createDirectories(dir);
		NbtIo.write(tag, file(player.getUUID()));
	}

	/** Возвращает игрока в исходное состояние. Файл удаляется только после сохранения игрока на диск. */
	void restore(ServerPlayer player, Cmd cmd) {
		Path file = file(player.getUUID());
		if (!Files.exists(file)) return;
		String name = player.getScoreboardName();
		try {
			CompoundTag tag = NbtIo.read(file);
			var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
			List<ItemStack> items = ItemStack.OPTIONAL_CODEC.listOf().parse(ops, tag.get("items")).getOrThrow();

			player.closeContainer();
			clearBuffs(name, cmd);
			Inventory inventory = player.getInventory();
			inventory.clearContent();
			for (int i = 0; i < items.size() && i < inventory.getContainerSize(); i++) inventory.setItem(i, items.get(i));
			cmd.run("gamemode %s %s", tag.getStringOr("mode", "survival"), name);
			cmd.run(String.format(Locale.ROOT, "execute in %s run tp %s %.3f %.3f %.3f %.2f %.2f",
					tag.getStringOr("dimension", "minecraft:overworld"), name,
					tag.getDoubleOr("x", 0), tag.getDoubleOr("y", 100), tag.getDoubleOr("z", 0),
					tag.getFloatOr("yaw", 0), tag.getFloatOr("pitch", 0)));
			player.clearFire();
			player.setHealth(Math.max(1F, Math.min(player.getMaxHealth(), tag.getFloatOr("health", 20F))));
			server.getPlayerList().saveAll();
			Files.delete(file);
		} catch (Exception e) {
			TowerMod.LOG.error("Cannot restore {}. Backup is kept at {}", name, file, e);
			cmd.tell(name, "red", "Не удалось вернуть вещи. Они целы в файле " + file.getFileName() + ", перезайди в мир.");
		}
	}

	static final String[][] MODIFIERS = {
		{"attack_damage", "power"}, {"max_health", "health"}, {"armor", "armor"}, {"movement_speed", "speed"},
		{"attack_speed", "haste"}, {"entity_interaction_range", "reach"}, {"jump_strength", "jump"}, {"safe_fall_distance", "fall"},
		{"max_health", "glass"}, {"jump_strength", "heavy"}, {"movement_speed", "slow"},
		{"max_health", "perk"}, {"armor", "perk"}, {"attack_damage", "perk"}};

	static void clearBuffs(String name, Cmd cmd) {
		cmd.run("effect clear %s", name);
		for (String[] m : MODIFIERS) cmd.run("attribute %s minecraft:%s modifier remove trialtower:%s", name, m[0], m[1]);
	}

	// ---------- Осколки, постоянные улучшения, рекорды ----------

	private CompoundTag read(String file) {
		try {
			Path path = dir.resolve(file);
			CompoundTag tag = Files.exists(path) ? NbtIo.read(path) : null;
			return tag == null ? new CompoundTag() : tag;
		} catch (IOException e) {
			TowerMod.LOG.error("Cannot read {}", file, e);
			return new CompoundTag();
		}
	}

	private void write(String file, CompoundTag tag) {
		try {
			Files.createDirectories(dir);
			NbtIo.write(tag, dir.resolve(file));
		} catch (IOException e) {
			TowerMod.LOG.error("Cannot write {}", file, e);
		}
	}

	int shards(UUID id) {
		return read("profiles.nbt").getIntOr(id + ".shards", 0);
	}

	int perk(UUID id, Perk perk) {
		return read("profiles.nbt").getIntOr(id + "." + perk.name(), 0);
	}

	void addShards(UUID id, int amount) {
		CompoundTag tag = read("profiles.nbt");
		tag.putInt(id + ".shards", tag.getIntOr(id + ".shards", 0) + amount);
		write("profiles.nbt", tag);
	}

	boolean buy(UUID id, Perk perk) {
		CompoundTag tag = read("profiles.nbt");
		int level = tag.getIntOr(id + "." + perk.name(), 0);
		int shards = tag.getIntOr(id + ".shards", 0);
		if (level >= perk.max || shards < perk.cost(level)) return false;
		tag.putInt(id + ".shards", shards - perk.cost(level));
		tag.putInt(id + "." + perk.name(), level + 1);
		write("profiles.nbt", tag);
		return true;
	}

	/** Рекорды: ключ вида "race.HARD", строка с именами и время в тиках. */
	boolean record(String key, String names, int ticks) {
		CompoundTag tag = read("records.nbt");
		int best = tag.getIntOr(key + ".time", Integer.MAX_VALUE);
		if (ticks >= best) return false;
		tag.putInt(key + ".time", ticks);
		tag.putString(key + ".names", names);
		write("records.nbt", tag);
		return true;
	}

	int recordTime(String key) {
		return read("records.nbt").getIntOr(key + ".time", -1);
	}

	String recordNames(String key) {
		return read("records.nbt").getStringOr(key + ".names", "");
	}

	/** Запоминаем место арены, чтобы убрать её после вылета сервера. */
	void saveArena(int x, int z, int towers) throws IOException {
		CompoundTag tag = new CompoundTag();
		tag.putInt("x", x);
		tag.putInt("z", z);
		tag.putInt("towers", towers);
		Files.createDirectories(dir);
		NbtIo.write(tag, dir.resolve("arena.nbt"));
	}

	int[] loadArena() {
		try {
			CompoundTag tag = NbtIo.read(dir.resolve("arena.nbt"));
			return tag == null ? null : new int[] {tag.getIntOr("x", 0), tag.getIntOr("z", 0), tag.getIntOr("towers", 1)};
		} catch (IOException e) {
			TowerMod.LOG.error("Cannot read arena file", e);
			return null;
		}
	}

	void deleteArena() {
		try {
			Files.deleteIfExists(dir.resolve("arena.nbt"));
		} catch (IOException e) {
			TowerMod.LOG.error("Cannot delete arena file", e);
		}
	}
}
