package dev.diyor.luckyrace;

import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Точка входа: регистрация предметов, блоков, команд и событий. */
public class LuckyRace implements ModInitializer {
	public static final String ID = "luckyrace";
	public static final Logger LOG = LoggerFactory.getLogger(ID);

	public static final Block COMMON = block("lucky_block");
	public static final Block RED = block("lucky_block_red");
	public static final Block BLUE = block("lucky_block_blue");

	public static final Block BLACK = block("lucky_block_black");
	public static final Block RAINBOW = block("lucky_block_rainbow");

	static final Game GAME = new Game();

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(ID, path);
	}

	private static Block block(String name) {
		ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id(name));
		Block block = new Block(BlockBehaviour.Properties.of()
				.setId(key).strength(0.5F).noLootTable().lightLevel(state -> 8));
		return Registry.register(BuiltInRegistries.BLOCK, key, block);
	}

	private static void item(Power power) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id(power.id));
		Item.Properties props = new Item.Properties().setId(key).stacksTo(power.maxStack)
				.component(DataComponents.LORE, new ItemLore(List.of(Component.translatable("item.luckyrace." + power.id + ".desc"))));
		Registry.register(BuiltInRegistries.ITEM, key, new LuckyItem(power, props));
	}

	@Override
	public void onInitialize() {
		for (Power power : Power.values()) item(power);

		CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) ->
				dispatcher.register(Commands.literal("lucky")
						.then(Commands.literal("join").executes(c -> run(() -> GAME.join(c.getSource().getPlayerOrException()))))
						.then(Commands.literal("leave").executes(c -> run(() -> GAME.leave(c.getSource().getPlayerOrException()))))
						.then(Commands.literal("start").executes(c -> run(() -> GAME.start(c.getSource().getPlayerOrException()))))
						.then(Commands.literal("help").executes(c -> run(() -> GAME.help(c.getSource().getPlayerOrException()))))
						.then(Commands.literal("stop").executes(c -> run(() -> GAME.stop(c.getSource().getPlayerOrException()))))));

		ServerLifecycleEvents.SERVER_STARTED.register(GAME::serverStarted);
		ServerLifecycleEvents.SERVER_STARTED.register(SelfTest::begin);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> GAME.serverStopping());
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> GAME.entityAppeared(entity));
		ServerTickEvents.END_SERVER_TICK.register(server -> GAME.tick());

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> GAME.playerJoined(handler.player));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> GAME.playerLeft(handler.player));

		PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, entity) ->
				level.isClientSide() || GAME.canBreak(player, level, pos));
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, entity) -> {
			if (player instanceof ServerPlayer sp) GAME.blockBroken(sp, pos, state);
		});

		AttackEntityCallback.EVENT.register((player, level, hand, target, hit) -> {
			if (!level.isClientSide() && player instanceof ServerPlayer a && target instanceof ServerPlayer b
					&& GAME.meleeWithPower(a, b)) return InteractionResult.SUCCESS;
			return InteractionResult.PASS;
		});
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
				!(entity instanceof ServerPlayer p) || GAME.allowDamage(p, source));
		ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
				!(entity instanceof ServerPlayer p) || GAME.allowDeath(p, source));
		LOG.info("Lucky Race loaded");
	}

	private interface Action { void run() throws com.mojang.brigadier.exceptions.CommandSyntaxException; }

	private static int run(Action action) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		action.run();
		return Command.SINGLE_SUCCESS;
	}
}
