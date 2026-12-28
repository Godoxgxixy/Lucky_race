package dev.diyor.tower;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Участник забега. */
final class Hero {
	/** PLAY: играет, DOWN: ждёт помощи, OUT: выбыл до следующего этажа. */
	enum State { PLAY, DOWN, OUT }

	final UUID id;
	final String name;
	final Map<Upgrade, Integer> upgrades = new EnumMap<>(Upgrade.class);
	List<Upgrade> cards = new ArrayList<>();
	State state = State.PLAY;
	Vec3 downAt;
	int downUntil;
	int revive;
	int backAt;
	int chancesUsed;
	int hits;
	int shieldAt;
	int safeUntil;
	boolean jumped;
	int deaths;
	int kills;
	int sabotages;
	int dizzyUntil;

	Hero(ServerPlayer p) {
		id = p.getUUID();
		name = p.getScoreboardName();
	}

	int level(Upgrade u) {
		return upgrades.getOrDefault(u, 0);
	}

	boolean playing() {
		return state == State.PLAY;
	}
}
