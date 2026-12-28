package dev.diyor.tower;

import java.util.Random;

enum RoomType {
	WAVES(true, false, FightRooms.Waves::new),
	CRYSTAL(true, false, FightRooms.Crystal::new),
	TURRETS(true, false, FightRooms.Turrets::new),
	ELITE(true, false, FightRooms.Elite::new),
	PARKOUR(false, false, PuzzleRooms.Parkour::new),
	MAZE(false, false, PuzzleRooms.Maze::new),
	LASERS(false, false, PuzzleRooms.Lasers::new),
	FALLING(false, false, PuzzleRooms.Falling::new),
	SEQUENCE(false, false, PuzzleRooms.Sequence::new),
	LAMPS(false, false, PuzzleRooms.Lamps::new),
	FLOOD(false, false, PuzzleRooms.Flood::new),
	LIARS(false, false, PuzzleRooms.Liars::new),
	GUARDIAN(true, true, Bosses.Guardian::new),
	HOST(true, true, Bosses.Host::new);

	interface Maker { Room make(Run run, Random random); }

	final boolean combat;
	final boolean boss;
	private final Maker maker;

	RoomType(boolean combat, boolean boss, Maker maker) {
		this.combat = combat;
		this.boss = boss;
		this.maker = maker;
	}

	Room create(Run run, Random random) {
		return maker.make(run, random);
	}
}
