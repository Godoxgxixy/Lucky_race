package dev.diyor.luckyrace;

import java.util.ArrayDeque;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;

/** Состояние одного участника. */
class Racer {
	record Moment(double x, double y, double z, float yaw, float pitch, float health) {}

	final UUID id;
	final String name;
	/** Дорожка, пройденные стены и сторона развилки меняются вместе, когда игроков меняют местами. */
	int lane;
	int passed;
	int side;
	int place;
	int falls;
	boolean alive = true;
	boolean hasWeapon;
	boolean hasArmor;
	boolean hasGadget;
	boolean magnet;
	int slamAt = -1;
	int nextMelee;
	int boostAt;
	int mirrorUntil;
	int cloudUntil;
	Vec3 ground;
	Task task;
	int taskCount;
	boolean taskDone;
	final ArrayDeque<Moment> history = new ArrayDeque<>();

	Racer(UUID id, String name, int lane) {
		this.id = id;
		this.name = name;
		this.lane = lane;
	}
}
