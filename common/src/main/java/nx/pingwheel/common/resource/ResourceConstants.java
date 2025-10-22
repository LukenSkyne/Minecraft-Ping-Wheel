package nx.pingwheel.common.resource;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import static nx.pingwheel.common.Global.MOD_ID;

public class ResourceConstants {
	private ResourceConstants() {}

	public static final ResourceLocation PING_SOUND_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "ping");
	public static final SoundEvent PING_SOUND_EVENT = SoundEvent.createVariableRangeEvent(PING_SOUND_ID);
	public static final ResourceLocation LOCK_SOUND_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "lock");
	public static final SoundEvent LOCK_SOUND_EVENT = SoundEvent.createVariableRangeEvent(LOCK_SOUND_ID);
	public static final ResourceLocation PING_TEXTURE_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/ping.png");
	public static final ResourceLocation LOCK_TEXTURE_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/lock.png");
	public static final ResourceLocation CROSS_TEXTURE_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/cross.png");
	public static final ResourceLocation ARROW_TEXTURE_ID = ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/arrow.png");
}
