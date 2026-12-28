package dev.diyor.tower;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Точка входа: предметы, команды и события. */
public class TowerMod implements ModInitializer {
	public static final String ID = "trialtower";
	public static final Logger LOG = LoggerFactory.getLogger(ID);
	static final Game GAME = new Game();

	private interface Action { void run(ServerPlayer p); }

	private static void item(String name, int number) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath(ID, name));
		Item.Properties props = new Item.Properties().setId(key).stacksTo(number > 0 ? 1 : 16);
		if (number == 0) props.component(DataComponents.LORE, new ItemLore(List.of(Component.translatable("item.trialtower.sabotage.desc"))));
		Registry.register(BuiltInRegistries.ITEM, key, new CardItem(number, props));
	}

	private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack> sub(String name, Action action) {
		return Commands.literal(name).executes(c -> run(c.getSource(), action));
	}

	private static int run(net.minecraft.commands.CommandSourceStack source, Action action) throws CommandSyntaxException {
		action.run(source.getPlayerOrException());
		return Command.SINGLE_SUCCESS;
	}

	@Override
	public void onInitialize() {
		for (int i = 1; i <= 4; i++) item("card_" + i, i);
		item("sabotage", 0);

		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
			var root = Commands.literal("tower")
					.then(sub("join", GAME::join)).then(sub("leave", GAME::leave)).then(sub("stop", GAME::stop))
					.then(sub("help", GAME::help)).then(sub("shop", GAME::shop)).then(sub("top", GAME::top))
					.then(sub("coop", p -> GAME.start(p, Game.Mode.COOP, ThreadLocalRandom.current().nextLong())))
					.then(sub("race", p -> GAME.start(p, Game.Mode.RACE, ThreadLocalRandom.current().nextLong())));
			var difficulty = Commands.literal("difficulty");
			for (Difficulty d : Difficulty.values()) difficulty.then(sub(d.name().toLowerCase(Locale.ROOT), p -> GAME.setDifficulty(p, d)));
			var buy = Commands.literal("buy");
			for (Perk perk : Perk.values()) buy.then(sub(perk.name().toLowerCase(Locale.ROOT), p -> GAME.buy(p, perk)));
			var pick = Commands.literal("pick");
			for (int i = 1; i <= 4; i++) {
				int index = i - 1;
				pick.then(sub(String.valueOf(i), p -> GAME.pick(p, index)));
			}
			dispatcher.register(root.then(difficulty).then(buy).then(pick));
		});

		ServerLifecycleEvents.SERVER_STARTED.register(GAME::serverStarted);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> GAME.serverStopping());
		ServerTickEvents.END_SERVER_TICK.register(server -> GAME.tick());
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> GAME.entityAppeared(entity));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> GAME.playerJoined(handler.player));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> GAME.playerLeft(handler.player));

		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) -> level.isClientSide() || GAME.canBreak(player, level, pos));
		UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (level.isClientSide() || hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
			// Карты работают, даже если смотреть на стену.
			GAME.useBlock(sp, hit.getBlockPos());
			return InteractionResult.PASS;
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !(entity instanceof ServerPlayer p) || GAME.allowDamage(p, source));
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> !(entity instanceof ServerPlayer p) || GAME.allowDeath(p));
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> GAME.afterDamage(entity, source, taken));
		ServerLivingEntityEvents.AFTER_DEATH.register(GAME::afterDeath);
		if (Boolean.getBoolean("trialtower.selftest")) SelfTest.register();
		LOG.info("Trial Tower loaded");
	}
}
