package dev.upgrader;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;

public class UpgraderMod implements ModInitializer {
	public static final String MOD_ID = "upgrader";

	public static Item UPGRADER;

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		// Предмет-рулетка
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, id("upgrader"));
		UPGRADER = Registry.register(
				BuiltInRegistries.ITEM,
				key,
				new UpgraderItem(new Item.Properties().stacksTo(1).setId(key)));

		// Пакеты: клиент -> сервер (запрос), сервер -> клиент (результат)
		PayloadTypeRegistry.serverboundPlay().register(UpgradeRequestPayload.TYPE, UpgradeRequestPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(UpgradeResultPayload.TYPE, UpgradeResultPayload.CODEC);

		ServerPlayNetworking.registerGlobalReceiver(UpgradeRequestPayload.TYPE,
				(payload, context) -> UpgradeLogic.handle(context.player(), payload));
	}
}
