package dev.diyor.tower;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/** Карта улучшения (номер от 1) или саботаж (номер 0). */
public class CardItem extends Item {
	private final int number;

	public CardItem(int number, Item.Properties properties) {
		super(properties);
		this.number = number;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
		if (number > 0) TowerMod.GAME.pick(sp, number - 1);
		else if (TowerMod.GAME.sabotage(sp)) player.getItemInHand(hand).shrink(1);
		return InteractionResult.SUCCESS;
	}
}
