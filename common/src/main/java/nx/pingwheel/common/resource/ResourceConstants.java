package nx.pingwheel.common.resource;

import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import static nx.pingwheel.common.Global.MOD_ID;

public class ResourceConstants {
	private ResourceConstants() {}

	public static final Identifier PING_SOUND_ID = Identifier.fromNamespaceAndPath(MOD_ID, "ping");
	public static final SoundEvent PING_SOUND_EVENT = SoundEvent.createVariableRangeEvent(PING_SOUND_ID);
	public static final Identifier LOCK_SOUND_ID = Identifier.fromNamespaceAndPath(MOD_ID, "lock");
	public static final SoundEvent LOCK_SOUND_EVENT = SoundEvent.createVariableRangeEvent(LOCK_SOUND_ID);
	public static final Identifier PING_TEXTURE_ID = Identifier.fromNamespaceAndPath(MOD_ID, "textures/ping.png");
	public static final Identifier LOCK_TEXTURE_ID = Identifier.fromNamespaceAndPath(MOD_ID, "textures/lock.png");
	public static final Identifier CROSS_TEXTURE_ID = Identifier.fromNamespaceAndPath(MOD_ID, "textures/cross.png");
	public static final Identifier ARROW_TEXTURE_ID = Identifier.fromNamespaceAndPath(MOD_ID, "textures/arrow.png");
}
