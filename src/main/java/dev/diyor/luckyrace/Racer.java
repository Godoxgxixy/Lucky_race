package dev.diyor.luckyrace;

import java.util.ArrayDeque;
import java.util.UUID;

/** Состояние одного участника. */
class Racer {
	record Moment(double x, double y, double z, float yaw, float pitch, float health) {}

	final UUID id;
	final String name;
	final int lane;
	int passed;
	int place;
	boolean alive = true;
	boolean hasWeapon;
	boolean hasArmor;
	boolean hasGadget;
	int slamAt = -1;
	int nextMelee;
	final ArrayDeque<Moment> history = new ArrayDeque<>();

	Racer(UUID id, String name, int lane) {
		this.id = id;
		this.name = name;
		this.lane = lane;
	}
}
