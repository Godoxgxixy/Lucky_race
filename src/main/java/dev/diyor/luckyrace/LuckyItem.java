package dev.diyor.luckyrace;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class LuckyItem extends Item {
	public final Power power;

	public LuckyItem(Power power, Item.Properties properties) {
		super(properties);
		this.power = power;
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
		ItemStack stack = player.getItemInHand(hand);
		if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.PASS;
		if (!LuckyRace.GAME.usePower(sp, power)) return InteractionResult.PASS;
		if (power.cooldown > 0) player.getCooldowns().addCooldown(stack, power.cooldown);
		if (power.consumable()) stack.shrink(1);
		return InteractionResult.SUCCESS;
	}
}
