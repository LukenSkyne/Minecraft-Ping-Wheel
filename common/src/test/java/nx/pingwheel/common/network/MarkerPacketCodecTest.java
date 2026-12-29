package nx.pingwheel.common.network;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.EntityLocator;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.domain.TargetKind;
import nx.pingwheel.common.marker.MarkerAnchor;
import nx.pingwheel.common.marker.MarkerRejectReason;
import nx.pingwheel.common.marker.MarkerRemovalReason;
import nx.pingwheel.common.marker.MarkerRequestKind;
import nx.pingwheel.common.marker.MarkerSnapshot;
import nx.pingwheel.common.marker.TargetKey;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationSection;
import nx.pingwheel.common.presentation.PresentationValue;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MarkerPacketCodecTest {

	private static final String UNICODE_DIMENSION = "pingforit:维度\\u00df\u00e9";
	private static final String UNICODE_BLOCK = "pingforit:方块\u00e9";
	private static final String UNICODE_TARGET_TYPE = "目标.type";
	private static final String UNICODE_PING_TYPE = "注意.type";
	private static final UUID ENTITY_ID = UUID.randomUUID();

	private static FriendlyByteBuf buffer() {
		return new FriendlyByteBuf(Unpooled.buffer());
	}

	@Test
	void targetRoundTripsForEveryKind() {
		Target[] targets = {
			new Target.EntityTarget("minecraft:overworld", ENTITY_ID),
			new Target.EntityTarget("minecraft:overworld", EntityLocator.runtimeId(17)),
			new Target.BlockTarget("minecraft:overworld", -5, 64, 200, "minecraft:chest"),
			Target.ExternalBlockTarget.candidate(
				"minecraft:overworld", "provider:test", "minecraft:chest", "candidate-locator", true),
			Target.ExternalBlockTarget.committed(
				"minecraft:overworld", "provider:test", "target-1", "minecraft:chest", "committed-locator", false),
			new Target.LocationTarget("minecraft:the_end", 12.5, -64.0, 0.25)
		};

		for (Target target : targets) {
			var buf = buffer();
			MarkerPacketCodec.writeTarget(buf, target);
			assertEquals(target, MarkerPacketCodec.readTarget(buf));
		}
	}

	@Test
	void targetPreservesUnicodeDimensionAndRegistryIds() {
		var blockTarget = new Target.BlockTarget(UNICODE_DIMENSION, 1, 2, 3, UNICODE_BLOCK);
		var entityTarget = new Target.EntityTarget(UNICODE_DIMENSION, ENTITY_ID);

		var buf = buffer();
		MarkerPacketCodec.writeTarget(buf, blockTarget);
		MarkerPacketCodec.writeTarget(buf, entityTarget);

		assertEquals(blockTarget, MarkerPacketCodec.readTarget(buf));
		assertEquals(entityTarget, MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void targetKeyRoundTripsForEveryKind() {
		TargetKey[] keys = {
			new TargetKey.EntityKey("minecraft:overworld", ENTITY_ID),
			new TargetKey.EntityKey("minecraft:overworld", EntityLocator.runtimeId(17)),
			new TargetKey.BlockKey("minecraft:overworld", -5, 64, 200, "minecraft:chest"),
			new TargetKey.ExternalBlockKey(
				"minecraft:overworld", "provider:test", "target-1", "minecraft:chest"),
			new TargetKey.LocationKey("minecraft:the_end", 12.5, -64.0, 0.25)
		};

		for (TargetKey key : keys) {
			var buf = buffer();
			MarkerPacketCodec.writeTargetKey(buf, key);
			assertEquals(key, MarkerPacketCodec.readTargetKey(buf));
		}
	}

	@Test
	void enumsRoundTripByStableName() {
		for (TargetKind value : TargetKind.values()) {
			var buf = buffer();
			MarkerPacketCodec.writeEnum(buf, value);
			assertEquals(value, MarkerPacketCodec.readEnum(buf, TargetKind.class));
		}

		for (MarkerRequestKind value : MarkerRequestKind.values()) {
			var buf = buffer();
			MarkerPacketCodec.writeEnum(buf, value);
			assertEquals(value, MarkerPacketCodec.readEnum(buf, MarkerRequestKind.class));
		}

		for (MarkerRejectReason value : MarkerRejectReason.values()) {
			var buf = buffer();
			MarkerPacketCodec.writeEnum(buf, value);
			assertEquals(value, MarkerPacketCodec.readEnum(buf, MarkerRejectReason.class));
		}

		for (MarkerRemovalReason value : MarkerRemovalReason.values()) {
			var buf = buffer();
			MarkerPacketCodec.writeEnum(buf, value);
			assertEquals(value, MarkerPacketCodec.readEnum(buf, MarkerRemovalReason.class));
		}
	}

	@Test
	void markerIdRoundTripsIncludingBounds() {
		for (long value : new long[] {0L, 1L, Long.MAX_VALUE}) {
			var buf = buffer();
			MarkerPacketCodec.writeMarkerId(buf, new MarkerId(value));
			assertEquals(new MarkerId(value), MarkerPacketCodec.readMarkerId(buf));
		}
	}

	@Test
	void anchorRoundTrips() {
		var anchor = new MarkerAnchor(0.5, -1.25, 100_000.75);

		var buf = buffer();
		MarkerPacketCodec.writeMarkerAnchor(buf, anchor);
		assertEquals(anchor, MarkerPacketCodec.readMarkerAnchor(buf));
	}

	@Test
	void ownerNameRoundTripsThroughTheBoundedUtfCodec() {
		for (String ownerName : new String[] {"Steve", "史蒂夫"}) {
			var buf = buffer();
			MarkerPacketCodec.writeOwnerName(buf, ownerName);

			assertEquals(ownerName, MarkerPacketCodec.readOwnerName(buf));
			assertEquals(0, buf.readableBytes());
		}
	}

	@Test
	void ownerNameCodecRejectsOverlongUtfValueOnRead() {
		var buf = buffer();
		String tooLong = "x".repeat(MarkerPacketCodec.MAX_OWNER_NAME_LENGTH + 1);
		buf.writeVarInt(tooLong.length());
		buf.writeBytes(tooLong.getBytes(StandardCharsets.UTF_8));

		assertThrows(RuntimeException.class, () -> MarkerPacketCodec.readOwnerName(buf));
	}

	@Test
	void snapshotRoundTrips() {
		var snapshot = new MarkerSnapshot(
			new MarkerId(99L),
			UUID.randomUUID(),
			Target.ExternalBlockTarget.committed(
				UNICODE_DIMENSION, "provider:test", "target-1", UNICODE_BLOCK, "locator", true),
			UNICODE_TARGET_TYPE,
			UNICODE_PING_TYPE,
			new MarkerAnchor(0.5, 64.0, -8.25),
			10L,
			1000L
		);

		var buf = buffer();
		MarkerPacketCodec.writeMarkerSnapshot(buf, snapshot);
		assertEquals(snapshot, MarkerPacketCodec.readMarkerSnapshot(buf));
	}

	@Test
	void externalBlockTargetKeyRoundTripsWithStableIdentityOnly() {
		Target.ExternalBlockTarget target = new Target.ExternalBlockTarget(
			UNICODE_DIMENSION, "provider:test", "target-1", UNICODE_BLOCK, "locator-a", true);
		TargetKey key = TargetKey.from(target);

		var targetBuffer = buffer();
		MarkerPacketCodec.writeTarget(targetBuffer, target);
		assertEquals(target, MarkerPacketCodec.readTarget(targetBuffer));

		var keyBuffer = buffer();
		MarkerPacketCodec.writeTargetKey(keyBuffer, key);
		assertEquals(key, MarkerPacketCodec.readTargetKey(keyBuffer));
	}

	@Test
	void committedMarkerSnapshotRejectsAnUncommittedExternalCandidate() {
		Target candidate = Target.ExternalBlockTarget.candidate(
			UNICODE_DIMENSION, "provider:test", UNICODE_BLOCK, "locator", true);

		assertThrows(IllegalArgumentException.class, () -> new MarkerSnapshot(
			new MarkerId(99L),
			UUID.randomUUID(),
			candidate,
			"block",
			"attention",
			new MarkerAnchor(0.5, 64.0, -8.25),
			10L,
			1000L));
	}

	@Test
	void rejectsUnknownTargetTag() {
		var buf = buffer();
		buf.writeUtf("NOPE", MarkerPacketCodec.MAX_ID_LENGTH);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsUnknownTargetKeyTag() {
		var buf = buffer();
		buf.writeUtf("NOPE", MarkerPacketCodec.MAX_ID_LENGTH);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTargetKey(buf));
	}

	@Test
	void rejectsUnknownExternalBlockVariantTag() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.BLOCK);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(99);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsEmptyStableIdForExternalTargetKey() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.BLOCK);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.BLOCK_TARGET_EXTERNAL_TAG);
		MarkerPacketCodec.writeIdString(buf, "provider:test");
		MarkerPacketCodec.writeIdString(buf, "");
		MarkerPacketCodec.writeIdString(buf, "minecraft:chest");

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTargetKey(buf));
	}

	@Test
	void rejectsInvalidExternalBlockClassificationByte() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.BLOCK);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.BLOCK_TARGET_EXTERNAL_TAG);
		MarkerPacketCodec.writeIdString(buf, "provider:test");
		MarkerPacketCodec.writeIdString(buf, "");
		MarkerPacketCodec.writeIdString(buf, "minecraft:chest");
		buf.writeUtf("locator", MarkerPacketCodec.MAX_EXTERNAL_PROVIDER_LOCATOR_LENGTH);
		buf.writeByte(2);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsOversizedExternalProviderLocatorOnRead() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.BLOCK);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.BLOCK_TARGET_EXTERNAL_TAG);
		MarkerPacketCodec.writeIdString(buf, "provider:test");
		MarkerPacketCodec.writeIdString(buf, "target-1");
		MarkerPacketCodec.writeIdString(buf, "minecraft:chest");
		String tooLong = "x".repeat(MarkerPacketCodec.MAX_EXTERNAL_PROVIDER_LOCATOR_LENGTH + 1);
		buf.writeVarInt(tooLong.length());
		buf.writeBytes(tooLong.getBytes(StandardCharsets.UTF_8));

		assertThrows(RuntimeException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void experienceOrbLocatorSurvivesPresentationCreateCreatedAndWinnerFlow() {
		Target orbTarget = new Target.EntityTarget(
			"minecraft:overworld", EntityLocator.runtimeId(23));
		PresentationC2SPacket create = PresentationC2SPacket.create(41L, 7L, orbTarget, "attention");

		var createBuffer = buffer();
		create.write(createBuffer);
		assertEquals(create, PresentationC2SPacket.readSafe(createBuffer));
		assertEquals(0, createBuffer.readableBytes());

		MarkerSnapshot snapshot = new MarkerSnapshot(
			new MarkerId(8L),
			UUID.randomUUID(),
			orbTarget,
			"entity",
			"attention",
			new MarkerAnchor(1.5, 64.0, -2.5),
			10L,
			500L);
		var nameRef = PresentationPropertyRef.root("minecraft:basic", "minecraft:target.name");
		var basic = new PresentationSection("minecraft:basic", 1,
			Map.of("minecraft:target.name", new PresentationValue.Text("{\"text\":\"orb\"}")), false);
		PresentationS2CPacket created = PresentationS2CPacket.created(41L, 2L, 1L, snapshot, "Steve", nameRef, basic);

		var createdBuffer = buffer();
		created.write(createdBuffer);
		var decodedCreated = PresentationS2CPacket.readSafe(createdBuffer);
		assertFalse(decodedCreated.isCorrupt());
		assertEquals(PresentationS2CPacket.Kind.CREATED, decodedCreated.kind());
		assertEquals(snapshot, decodedCreated.snapshot());
		assertEquals(created.epoch(), decodedCreated.epoch());
		assertEquals(created.view(), decodedCreated.view());
		assertEquals(created.revision(), decodedCreated.revision());
		assertEquals("Steve", decodedCreated.ownerName());
		assertEquals(nameRef, decodedCreated.defaultRef());
		assertEquals(created.content(), decodedCreated.content());
		assertArrayEquals(created.sectionBytes(), decodedCreated.sectionBytes());
		assertEquals(0, createdBuffer.readableBytes());

		PresentationS2CPacket winner = PresentationS2CPacket.winner(
			41L, 2L, TargetKey.from(orbTarget), Optional.of(snapshot.id()));
		var winnerBuffer = buffer();
		winner.write(winnerBuffer);
		var decodedWinner = PresentationS2CPacket.readSafe(winnerBuffer);
		assertFalse(decodedWinner.isCorrupt());
		assertEquals(PresentationS2CPacket.Kind.WINNER, decodedWinner.kind());
		assertEquals(TargetKey.from(orbTarget), decodedWinner.targetKey());
		assertEquals(Optional.of(snapshot.id()), decodedWinner.winnerId());
		assertEquals(0, winnerBuffer.readableBytes());
	}

	@Test
	void rejectsUnknownEntityLocatorTag() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(99);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsUnknownEntityLocatorTagForTargetKey() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(99);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTargetKey(buf));
	}

	@Test
	void rejectsNegativeRuntimeEntityLocatorId() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.ENTITY_LOCATOR_RUNTIME_ID_TAG);
		buf.writeVarInt(-1);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsNegativeRuntimeEntityLocatorIdForTargetKey() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.ENTITY_LOCATOR_RUNTIME_ID_TAG);
		buf.writeVarInt(-1);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTargetKey(buf));
	}

	@Test
	void rejectsTruncatedRuntimeEntityLocator() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, "minecraft:overworld");
		buf.writeVarInt(MarkerPacketCodec.ENTITY_LOCATOR_RUNTIME_ID_TAG);

		assertThrows(RuntimeException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsUnknownEnumName() {
		var buf = buffer();
		buf.writeUtf("NOPE", MarkerPacketCodec.MAX_ID_LENGTH);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readEnum(buf, MarkerRejectReason.class));
	}

	@Test
	void rejectsOverlongIdStringOnRead() {
		var buf = buffer();
		buf.writeUtf("x".repeat(MarkerPacketCodec.MAX_ID_LENGTH * 40));

		assertThrows(Exception.class, () -> MarkerPacketCodec.readIdString(buf));
	}

	@Test
	void idStringAcceptsExactlyMaxLengthOnWriteAndRead() {
		String value = "x".repeat(MarkerPacketCodec.MAX_ID_LENGTH);

		var buf = buffer();
		MarkerPacketCodec.writeIdString(buf, value);

		assertEquals(value, MarkerPacketCodec.readIdString(buf));
		assertEquals(0, buf.readableBytes());
	}

	@Test
	void idStringRejectsOneOverMaxLengthOnWriteAndRead() {
		String tooLong = "x".repeat(MarkerPacketCodec.MAX_ID_LENGTH + 1);

		assertThrows(RuntimeException.class,
			() -> MarkerPacketCodec.writeIdString(buffer(), tooLong));

		var buf = buffer();
		buf.writeUtf(tooLong);

		assertThrows(RuntimeException.class, () -> MarkerPacketCodec.readIdString(buf));
	}

	@Test
	void rejectsOverlongIdStringOnWrite() {
		var buf = buffer();

		assertThrows(RuntimeException.class,
			() -> MarkerPacketCodec.writeIdString(buf, "x".repeat(MarkerPacketCodec.MAX_ID_LENGTH + 1)));
	}

	@Test
	void rejectsNegativeMarkerIdOnRead() {
		var buf = buffer();
		buf.writeLong(-1L);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readMarkerId(buf));
	}

	@Test
	void rejectsBlankDimensionIdOnRead() {
		var buf = buffer();
		MarkerPacketCodec.writeEnum(buf, TargetKind.ENTITY);
		MarkerPacketCodec.writeIdString(buf, " ");
		// The uuid must be present so the record constructor reaches the
		// dimension validation instead of failing on a truncated buffer.
		buf.writeVarInt(MarkerPacketCodec.ENTITY_LOCATOR_UUID_TAG);
		buf.writeUUID(ENTITY_ID);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readTarget(buf));
	}

	@Test
	void rejectsNonFiniteAnchorCoordinatesOnRead() {
		var buf = buffer();
		buf.writeDouble(Double.NaN);
		buf.writeDouble(0.0);
		buf.writeDouble(0.0);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readMarkerAnchor(buf));
	}

	@Test
	void rejectsBlankSnapshotTypeIdsOnRead() {
		var buf = buffer();
		MarkerPacketCodec.writeMarkerId(buf, new MarkerId(1L));
		buf.writeUUID(UUID.randomUUID());
		@NotNull Target target = new Target.LocationTarget("minecraft:overworld", 0, 0, 0);
		MarkerPacketCodec.writeTarget(buf, target);
		MarkerPacketCodec.writeTargetKey(buf, TargetKey.from(target));
		MarkerPacketCodec.writeIdString(buf, " ");
		MarkerPacketCodec.writeIdString(buf, "attention");
		MarkerPacketCodec.writeMarkerAnchor(buf, new MarkerAnchor(0, 0, 0));
		buf.writeLong(1L);
		buf.writeLong(100L);
		buf.writeByte(0);

		assertThrows(IllegalArgumentException.class, () -> MarkerPacketCodec.readMarkerSnapshot(buf));
	}
}
