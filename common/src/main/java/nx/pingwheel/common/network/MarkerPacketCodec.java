package nx.pingwheel.common.network;

import java.util.Objects;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

import net.minecraft.network.FriendlyByteBuf;

import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetKind;
import nx.pingwheel.common.easteregg.EasterEgg;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;
import org.jetbrains.annotations.NotNull;

/**
 * Centralized, symmetric wire encoding for the marker network model.
 *
 * <p>Every write has an exact matching read in the same order. String ids
 * (dimension, block registry, provider, stable target, ping/target type, enum
 * tags) are capped UTF and preserved verbatim; the opaque external provider
 * locator has its own bounded UTF cap. Enums use stable names or explicit wire
 * ids (never ordinal). Unknown values are rejected by throwing, which lets
 * {@link PacketHandler#readSafe} fall back to a corrupt packet instead of
 * accepting fabricated values.
 *
 * <p>Only {@code net.minecraft.network.FriendlyByteBuf} and plain JDK types
 * are used: no optional-mod classes, no client-only imports, and no loader
 * specific types appear here.
 */
public final class MarkerPacketCodec {

	public static final int MAX_ID_LENGTH = 256;
	public static final int MAX_OWNER_NAME_LENGTH = MAX_ID_LENGTH;
	public static final int EASTER_EGG_BYTES = Byte.BYTES;
	public static final int MAX_EXTERNAL_PROVIDER_LOCATOR_LENGTH =
		Target.ExternalBlockTarget.MAX_PROVIDER_LOCATOR_LENGTH;

	/** Explicit block target variant tag for the ordinary vanilla block form. */
	public static final int BLOCK_TARGET_STANDARD_TAG = 0;

	/** Explicit block target variant tag for the external provider form. */
	public static final int BLOCK_TARGET_EXTERNAL_TAG = 1;
	/** Server-to-client key variants only; never accepted as block Target tags. */
	public static final int BLOCK_KEY_DOUBLE_CHEST_TAG = 2;
	public static final int BLOCK_KEY_VAULT_TAG = 3;
	public static final int BLOCK_KEY_CREATE_TANK_TAG = 4;

	private MarkerPacketCodec() {}

	// --- primitive ids ---

	public static void writeIdString(FriendlyByteBuf buf, String value) {
		buf.writeUtf(value, MAX_ID_LENGTH);
	}

	public static String readIdString(FriendlyByteBuf buf) {
		return buf.readUtf(MAX_ID_LENGTH);
	}

	// --- authoritative owner profile name ---

	public static void writeOwnerName(FriendlyByteBuf buf, String ownerName) {
		buf.writeUtf(Objects.requireNonNull(ownerName, "ownerName"), MAX_OWNER_NAME_LENGTH);
	}

	public static String readOwnerName(FriendlyByteBuf buf) {
		return buf.readUtf(MAX_OWNER_NAME_LENGTH);
	}

	// --- enums (by stable name, never ordinal) ---

	public static <E extends Enum<E>> void writeEnum(FriendlyByteBuf buf, E value) {
		buf.writeUtf(value.name(), MAX_ID_LENGTH);
	}

	public static <E extends Enum<E>> E readEnum(FriendlyByteBuf buf, Class<E> enumClass) {
		return Enum.valueOf(enumClass, buf.readUtf(MAX_ID_LENGTH));
	}

	// --- target ---

	/** Explicit, stable wire tag for the UUID entity locator variant. */
	public static final int ENTITY_LOCATOR_UUID_TAG = EntityLocator.Kind.UUID.wireTag();

	/** Explicit, stable wire tag for the runtime-id entity locator variant. */
	public static final int ENTITY_LOCATOR_RUNTIME_ID_TAG = EntityLocator.Kind.RUNTIME_ID.wireTag();

	public static void writeTarget(FriendlyByteBuf buf, Target target) {
		Objects.requireNonNull(target, "target");
		writeEnum(buf, target.kind());
		writeIdString(buf, target.dimensionId());

		switch (target) {
			case Target.EntityTarget entity -> writeEntityLocator(buf, entity.locator());
			case Target.BlockTarget block -> {
				buf.writeVarInt(BLOCK_TARGET_STANDARD_TAG);
				buf.writeInt(block.x());
				buf.writeInt(block.y());
				buf.writeInt(block.z());
				writeIdString(buf, block.blockRegistryId());
			}
			case Target.ExternalBlockTarget external -> {
				buf.writeVarInt(BLOCK_TARGET_EXTERNAL_TAG);
				writeIdString(buf, external.providerId());
				writeIdString(buf, external.stableTargetId());
				writeIdString(buf, external.expectedBlockRegistryId());
				buf.writeUtf(external.providerLocator(), MAX_EXTERNAL_PROVIDER_LOCATOR_LENGTH);
				writeStrictBoolean(buf, external.hasBlockEntity());
			}
			case Target.LocationTarget location -> {
				buf.writeDouble(location.x());
				buf.writeDouble(location.y());
				buf.writeDouble(location.z());
			}
		}
	}

	public static Target readTarget(FriendlyByteBuf buf) {
		TargetKind kind = readEnum(buf, TargetKind.class);
		String dimensionId = readIdString(buf);

		return switch (kind) {
			case ENTITY -> new Target.EntityTarget(dimensionId, readEntityLocator(buf));
			case BLOCK -> readBlockTarget(buf, dimensionId);
			case LOCATION -> new Target.LocationTarget(
				dimensionId, buf.readDouble(), buf.readDouble(), buf.readDouble());
		};
	}

	// --- target key ---

	public static void writeTargetKey(FriendlyByteBuf buf, TargetKey targetKey) {
		Objects.requireNonNull(targetKey, "targetKey");
		writeEnum(buf, kindOf(targetKey));
		writeIdString(buf, targetKey.dimensionId());

		switch (targetKey) {
			case TargetKey.EntityKey entity -> writeEntityLocator(buf, entity.locator());
			case TargetKey.BlockKey block -> {
				buf.writeVarInt(BLOCK_TARGET_STANDARD_TAG);
				buf.writeInt(block.x());
				buf.writeInt(block.y());
				buf.writeInt(block.z());
				writeIdString(buf, block.blockRegistryId());
			}
			case TargetKey.ExternalBlockKey external -> {
				buf.writeVarInt(BLOCK_TARGET_EXTERNAL_TAG);
				writeIdString(buf, external.providerId());
				writeIdString(buf, external.stableTargetId());
				writeIdString(buf, external.expectedBlockRegistryId());
			}
			case TargetKey.DoubleChestKey chest -> {
				buf.writeVarInt(BLOCK_KEY_DOUBLE_CHEST_TAG);
				buf.writeInt(chest.firstX()); buf.writeInt(chest.firstY()); buf.writeInt(chest.firstZ());
				buf.writeInt(chest.secondX()); buf.writeInt(chest.secondY()); buf.writeInt(chest.secondZ());
				writeIdString(buf, chest.blockRegistryId());
			}
			case TargetKey.VaultKey vault -> {
				buf.writeVarInt(BLOCK_KEY_VAULT_TAG);
				buf.writeInt(vault.controllerX()); buf.writeInt(vault.controllerY()); buf.writeInt(vault.controllerZ());
				writeIdString(buf, vault.blockRegistryId());
			}
			case TargetKey.CreateTankKey tank -> {
				buf.writeVarInt(BLOCK_KEY_CREATE_TANK_TAG);
				buf.writeInt(tank.controllerX()); buf.writeInt(tank.controllerY()); buf.writeInt(tank.controllerZ());
				writeIdString(buf, tank.blockRegistryId());
			}
			case TargetKey.LocationKey location -> {
				buf.writeDouble(location.x());
				buf.writeDouble(location.y());
				buf.writeDouble(location.z());
			}
		}
	}

	public static TargetKey readTargetKey(FriendlyByteBuf buf) {
		TargetKind kind = TargetKind.valueOf(readKeyIdString(buf));
		String dimensionId = readKeyIdString(buf);

		return switch (kind) {
			case ENTITY -> new TargetKey.EntityKey(dimensionId, readKeyEntityLocator(buf));
			case BLOCK -> readBlockTargetKey(buf, dimensionId);
			case LOCATION -> new TargetKey.LocationKey(
				dimensionId, buf.readDouble(), buf.readDouble(), buf.readDouble());
		};
	}

	/**
	 * Encodes an entity locator as its explicit stable tag followed by the
	 * representation selected by that tag.
	 */
	public static void writeEntityLocator(FriendlyByteBuf buf, EntityLocator locator) {
		Objects.requireNonNull(locator, "locator");
		buf.writeVarInt(locator.wireTag());

		switch (locator) {
			case EntityLocator.UUID uuid -> buf.writeUUID(uuid.value());
			case EntityLocator.RuntimeId runtimeId -> buf.writeVarInt(runtimeId.value());
		}
	}

	/**
	 * Decodes an entity locator and rejects unknown or negative values. Truncated
	 * reads retain FriendlyByteBuf's existing exception behavior so packet
	 * read-safe wrappers can mark the packet corrupt.
	 */
	public static EntityLocator readEntityLocator(FriendlyByteBuf buf) {
		EntityLocator.Kind kind = EntityLocator.kindFromWireTag(buf.readVarInt());

		return switch (kind) {
			case UUID -> EntityLocator.uuid(buf.readUUID());
			case RUNTIME_ID -> {
				int value = buf.readVarInt();

				if (value < 0) {
					throw new IllegalArgumentException("Entity runtime id must be non-negative: " + value);
				}

				yield EntityLocator.runtimeId(value);
			}
		};
	}

	private static TargetKind kindOf(TargetKey targetKey) {
		return switch (targetKey) {
			case TargetKey.EntityKey ignored -> TargetKind.ENTITY;
			case TargetKey.BlockKey ignored -> TargetKind.BLOCK;
			case TargetKey.DoubleChestKey ignored -> TargetKind.BLOCK;
			case TargetKey.VaultKey ignored -> TargetKind.BLOCK;
			case TargetKey.CreateTankKey ignored -> TargetKind.BLOCK;
			case TargetKey.ExternalBlockKey ignored -> TargetKind.BLOCK;
			case TargetKey.LocationKey ignored -> TargetKind.LOCATION;
		};
	}

	private static Target readBlockTarget(FriendlyByteBuf buf, String dimensionId) {
		return switch (readBlockVariantTag(buf)) {
			case BLOCK_TARGET_STANDARD_TAG -> new Target.BlockTarget(
				dimensionId, buf.readInt(), buf.readInt(), buf.readInt(), readIdString(buf));
			case BLOCK_TARGET_EXTERNAL_TAG -> new Target.ExternalBlockTarget(
				dimensionId,
				readIdString(buf),
				readIdString(buf),
				readIdString(buf),
				buf.readUtf(MAX_EXTERNAL_PROVIDER_LOCATOR_LENGTH),
				readStrictBoolean(buf));
			default -> throw new IllegalArgumentException("Unknown block target variant tag");
		};
	}

	private static TargetKey readBlockTargetKey(FriendlyByteBuf buf, String dimensionId) {
		return switch (StrictPacketCodec.readVarInt(buf)) {
			case BLOCK_TARGET_STANDARD_TAG -> new TargetKey.BlockKey(
				dimensionId, buf.readInt(), buf.readInt(), buf.readInt(), readKeyIdString(buf));
			case BLOCK_TARGET_EXTERNAL_TAG -> new TargetKey.ExternalBlockKey(
				dimensionId, readKeyIdString(buf), readKeyIdString(buf), readKeyIdString(buf));
			case BLOCK_KEY_DOUBLE_CHEST_TAG -> new TargetKey.DoubleChestKey(dimensionId,
				buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), buf.readInt(), readKeyIdString(buf));
			case BLOCK_KEY_VAULT_TAG -> new TargetKey.VaultKey(dimensionId,
				buf.readInt(), buf.readInt(), buf.readInt(), readKeyIdString(buf));
			case BLOCK_KEY_CREATE_TANK_TAG -> new TargetKey.CreateTankKey(dimensionId,
				buf.readInt(), buf.readInt(), buf.readInt(), readKeyIdString(buf));
			default -> throw new IllegalArgumentException("Unknown block target variant tag");
		};
	}

	private static EntityLocator readKeyEntityLocator(FriendlyByteBuf buf) {
		return switch (EntityLocator.kindFromWireTag(StrictPacketCodec.readVarInt(buf))) {
			case UUID -> EntityLocator.uuid(buf.readUUID());
			case RUNTIME_ID -> EntityLocator.runtimeId(StrictPacketCodec.readVarInt(buf));
		};
	}

	/** Key identity is never repaired by replacement UTF characters or overlong lengths. */
	private static String readKeyIdString(FriendlyByteBuf buf) {
		int length = StrictPacketCodec.readVarInt(buf);
		if (length > MAX_ID_LENGTH * 3 || length > buf.readableBytes()) throw new IllegalArgumentException("invalid key UTF length");
		byte[] bytes = new byte[length];
		buf.readBytes(bytes);
		try {
			String value = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
			if (value.length() > MAX_ID_LENGTH) throw new IllegalArgumentException("invalid key UTF size");
			return value;
		} catch (CharacterCodingException malformed) {
			throw new IllegalArgumentException("invalid key UTF bytes", malformed);
		}
	}

	private static int readBlockVariantTag(FriendlyByteBuf buf) {
		return buf.readVarInt();
	}

	private static void writeStrictBoolean(FriendlyByteBuf buf, boolean value) {
		buf.writeByte(value ? 1 : 0);
	}

	private static boolean readStrictBoolean(FriendlyByteBuf buf) {
		return switch (buf.readUnsignedByte()) {
			case 0 -> false;
			case 1 -> true;
			default -> throw new IllegalArgumentException("Invalid boolean value");
		};
	}

	// --- marker id ---

	public static void writeMarkerId(FriendlyByteBuf buf, MarkerId markerId) {
		buf.writeLong(markerId.value());
	}

	public static MarkerId readMarkerId(FriendlyByteBuf buf) {
		return new MarkerId(buf.readLong());
	}

	// --- anchor ---

	public static void writeMarkerAnchor(FriendlyByteBuf buf, MarkerAnchor anchor) {
		buf.writeDouble(anchor.x());
		buf.writeDouble(anchor.y());
		buf.writeDouble(anchor.z());
	}

	public static MarkerAnchor readMarkerAnchor(FriendlyByteBuf buf) {
		return new MarkerAnchor(buf.readDouble(), buf.readDouble(), buf.readDouble());
	}

	// --- snapshot ---

	public static void writeMarkerSnapshot(@NotNull FriendlyByteBuf buf, @NotNull MarkerSnapshot snapshot) {
		writeMarkerId(buf, snapshot.id());
		buf.writeUUID(snapshot.owner());
		writeTarget(buf, snapshot.target());
		writeTargetKey(buf, snapshot.targetKey());
		writeIdString(buf, snapshot.targetTypeId());
		writeIdString(buf, snapshot.pingTypeId());
		writeMarkerAnchor(buf, snapshot.anchor());
		buf.writeLong(snapshot.arrivalTick());
		buf.writeLong(snapshot.expiresAtTick());
		buf.writeByte(snapshot.easterEgg().wireId());
	}

	public static @NotNull MarkerSnapshot readMarkerSnapshot(@NotNull FriendlyByteBuf buf) {
		return new MarkerSnapshot(
			readMarkerId(buf),
			buf.readUUID(),
			readTarget(buf),
			readTargetKey(buf),
			readIdString(buf),
			readIdString(buf),
			readMarkerAnchor(buf),
			buf.readLong(),
			buf.readLong(),
			EasterEgg.fromWireId(buf.readUnsignedByte())
		);
	}
}
