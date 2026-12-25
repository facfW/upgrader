package dev.upgrader;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Сервер -> клиент: результат прокрутки (для анимации). */
public record UpgradeResultPayload(boolean success, int chancePermille) implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<UpgradeResultPayload> TYPE =
			new CustomPacketPayload.Type<>(UpgraderMod.id("upgrade_result"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeResultPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.BOOL, UpgradeResultPayload::success,
			ByteBufCodecs.VAR_INT, UpgradeResultPayload::chancePermille,
			UpgradeResultPayload::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
