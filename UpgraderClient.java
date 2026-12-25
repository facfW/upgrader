package dev.upgrader.client;

import dev.upgrader.UpgradeResultPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

public class UpgraderClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ClientPlayNetworking.registerGlobalReceiver(UpgradeResultPayload.TYPE, (payload, context) -> {
			UpgraderScreen screen = UpgraderScreen.current;
			if (screen != null) {
				screen.onResult(payload.success());
			}
		});
	}

	/**
	 * Открывает экран рулетки.
	 * ЕСЛИ ТУТ ОШИБКА СБОРКИ про setScreen: в 26.x метод мог переехать.
	 * Варианты: Minecraft.getInstance().setScreen(screen) либо Minecraft.getInstance().gui.setScreen(screen).
	 */
	public static void openScreen() {
		Minecraft mc = Minecraft.getInstance();
		mc.gui.setScreen(new UpgraderScreen());
	}
}
