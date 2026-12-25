package dev.upgrader;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Клиент -> сервер: "хочу обменять N предметов из слота на M предметов целевого типа". */
public record UpgradeRequestPayload(int slot, int sourceCount, String targetId, int targetCount)
		implements CustomPacketPayload {

	public static final CustomPacketPayload.Type<UpgradeRequestPayload> TYPE =
			new CustomPacketPayload.Type<>(UpgraderMod.id("upgrade_request"));

	public static final StreamCodec<RegistryFriendlyByteBuf, UpgradeRequestPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, UpgradeRequestPayload::slot,
			ByteBufCodecs.VAR_INT, UpgradeRequestPayload::sourceCount,
			ByteBufCodecs.STRING_UTF8, UpgradeRequestPayload::targetId,
			ByteBufCodecs.VAR_INT, UpgradeRequestPayload::targetCount,
			UpgradeRequestPayload::new);

	@Override
	public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
		return TYPE;
	}
}
