package nx.pingwheel.common.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonIOException;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import lombok.Getter;
import lombok.SneakyThrows;
import nx.pingwheel.common.diagnostics.SafeDiagnosticValue;
import nx.pingwheel.common.monitor.MonitorSchema.Metric;
import nx.pingwheel.common.presentation.PresentationPropertyRef;
import nx.pingwheel.common.presentation.PresentationSettings;
import nx.pingwheel.common.platform.IPlatformContextService;
import org.apache.logging.log4j.Level;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static nx.pingwheel.common.Global.MOD_ID;

public class ConfigHandler <T extends IConfig> {

	private final Gson gson;
	private final Gson documentGson;
	private final Class<T> configType;
	private final Path configPath;
	private final boolean recoverInvalidConfig;
	private final BackupWriter backupWriter;
	private final PingForItVersion modVersion;
	private final AtomicConfigWriter atomicConfigWriter;
	private final ConfigRuntime<T> runtime;
	private SaveProtection saveProtection;
	private @Nullable PendingMigration pendingMigration;

	@Getter
	private T config;
	// Detached model values, never the raw file or the migration preservation base.
	private @Nullable JsonObject savedModel;

	public static <T extends IConfig> ConfigHandler<T> of(Class<T> configType, String configExtension) {
		return new ConfigHandler<>(configType, IPlatformContextService.INSTANCE.resolveConfigDir(MOD_ID + configExtension));
	}

	static <T extends IConfig> ConfigHandler<T> of(Class<T> configType, String configExtension, ConfigRuntime<T> runtime) {
		return new ConfigHandler<>(configType, IPlatformContextService.INSTANCE.resolveConfigDir(MOD_ID + configExtension), runtime);
	}

	public ConfigHandler(Class<T> configType, Path configPath) {
		this(
			configType,
			configPath,
			ConfigHandler::writeBackupFile,
			IPlatformContextService.INSTANCE.getSelfModVersion(),
			ConfigHandler::writeAtomically);
	}

	private ConfigHandler(Class<T> configType, Path configPath, ConfigRuntime<T> runtime) {
		this(configType, configPath, ConfigHandler::writeBackupFile,
			IPlatformContextService.INSTANCE.getSelfModVersion(), ConfigHandler::writeAtomically, runtime);
	}

	ConfigHandler(Class<T> configType, Path configPath, BackupWriter backupWriter) {
		this(
			configType,
			configPath,
			backupWriter,
			IPlatformContextService.INSTANCE.getSelfModVersion(),
			ConfigHandler::writeAtomically);
	}

	ConfigHandler(Class<T> configType, Path configPath, String modVersion) {
		this(configType, configPath, ConfigHandler::writeBackupFile, modVersion, ConfigHandler::writeAtomically);
	}

	ConfigHandler(Class<T> configType, Path configPath, String modVersion, ConfigRuntime<T> runtime) {
		this(configType, configPath, ConfigHandler::writeBackupFile, modVersion, ConfigHandler::writeAtomically, runtime);
	}

	ConfigHandler(Class<T> configType, Path configPath, BackupWriter backupWriter, String modVersion) {
		this(configType, configPath, backupWriter, modVersion, ConfigHandler::writeAtomically);
	}

	ConfigHandler(
		Class<T> configType,
		Path configPath,
		BackupWriter backupWriter,
		String modVersion,
		AtomicConfigWriter atomicConfigWriter) {
		this(configType, configPath, backupWriter, modVersion, atomicConfigWriter, ConfigRuntime.fixture());
	}

	ConfigHandler(Class<T> configType, Path configPath, BackupWriter backupWriter, String modVersion,
		AtomicConfigWriter atomicConfigWriter, ConfigRuntime<T> runtime) {
		this.gson = new GsonBuilder()
			.setPrettyPrinting()
			// IntLimit carries its model default in the owning field, so a
			// persisted object that omits or nulls the finite value needs
			// presence-aware parsing before InventorySettings validation.
			.registerTypeAdapter(IntLimit.class, new IntLimitDeserializer())
			.create();
		// Model nulls remain omitted above; explicit nulls already present in the
		// merged raw document must survive its final tree-only serialization.
		this.documentGson = gson.newBuilder().serializeNulls().create();
		this.configType = Objects.requireNonNull(configType, "configType");
		this.configPath = Objects.requireNonNull(configPath, "configPath");
		this.backupWriter = Objects.requireNonNull(backupWriter, "backupWriter");
		this.modVersion = PingForItVersion.parse(modVersion);
		this.atomicConfigWriter = Objects.requireNonNull(atomicConfigWriter, "atomicConfigWriter");
		this.runtime = Objects.requireNonNull(runtime, "runtime");

		this.config = createDefaultConfig();
		publishProfile();
		this.recoverInvalidConfig = this.config.recoverInvalidOnLoad();
		this.saveProtection = SaveProtection.NONE;
		this.pendingMigration = null;
	}

	public Path getConfigPath() {
		return configPath;
	}

	public synchronized void save() {
		publishProfile();
		saveInternal();
	}

	/**
	 * Saves the current config and reports whether the file was written or was
	 * already up to date. Callers that must not close before persistence should
	 * use this result-bearing variant.
	 */
	public synchronized boolean saveSafely() {
		publishProfile();
		return saveInternal();
	}

	/**
	 * Applies one edit and performs the ordinary save under the same lock, so
	 * save protection cannot change between the eligibility check and the
	 * write. A protected file rejects the edit before the callback runs. An
	 * ordinary write failure keeps the already-applied value because the
	 * normal save may already have run update notifications.
	 *
	 * @return whether the file was written or was already up to date
	 */
	public synchronized boolean editAndSaveIfWritable(Consumer<T> edit) {
		Objects.requireNonNull(edit, "edit");
		if (saveProtection != SaveProtection.NONE) {
			return false;
		}

		edit.accept(config);
		return saveSafely();
	}

	/** Persists already-applied configuration without invoking domain update callbacks. */
	public synchronized boolean saveWithoutUpdate() {
		publishProfile();
		return saveInternal(false, false);
	}

	/**
	 * Replaces the complete config object with a freshly constructed default
	 * instance and persists it immediately.
	 */
	public synchronized void resetToDefaults() {
		@Nullable PendingMigration migration = pendingMigration;
		if (migration != null && !ensurePendingMigrationSourceCurrent(migration)) {
			config = createDefaultConfig();
			publishProfile();
			if (saveProtection != SaveProtection.NONE) {
				return;
			}
		}

		pendingMigration = null;
		config = createDefaultConfig();
		publishProfile();
		saveInternal(true);
	}

	private boolean saveInternal() {
		return saveInternal(false);
	}

	private boolean saveInternal(boolean force) {
		return saveInternal(force, true);
	}

	private boolean saveInternal(boolean force, boolean invokeUpdate) {
		return saveResult(force, invokeUpdate).successful();
	}

	private SaveResult saveResult(boolean force, boolean invokeUpdate) {
		publishProfile();
		if (saveProtection != SaveProtection.NONE) {
			runtime.logger().atDetailed().report(Level.DEBUG, "config-save", "protected",
				"The configuration save was skipped because the configuration file is protected from overwriting.",
				() -> "type=" + configType.getSimpleName() + " path=" + configPath + " reason=" + saveProtection.description,
				null);
			return SaveResult.PROTECTED;
		}

		@Nullable PendingMigration migration = pendingMigration;
		if (migration != null) {
			return savePendingMigration(migration, invokeUpdate) ? SaveResult.WRITTEN : SaveResult.FAILED;
		}

		try {
			if (!force && matchesSavedModel() && Files.exists(configPath)) {
				return SaveResult.UNCHANGED;
			}
			writeConfig(invokeUpdate, "", null);
		} catch (Exception e) {
			logFailure("save", "PingForIt could not save the configuration file.", null, e);
			return SaveResult.FAILED;
		}

		runtime.logger().atDetailed().report(Level.INFO, "config-save", "saved",
			"PingForIt saved the configuration file.",
			() -> "type=" + configType.getSimpleName() + " path=" + configPath, null);
		return SaveResult.WRITTEN;
	}

	@SneakyThrows
	public synchronized void load() {
		runtime.beginLoad();
		pendingMigration = null;
		if (!Files.exists(configPath)) {
			savedModel = null;
			config = createDefaultConfig();
			publishProfile();
			saveProtection = SaveProtection.NONE;
			saveInternal();
			return;
		}

		if (recoverInvalidConfig) {
			loadWithClientRecovery();
			return;
		}

		loadWithLegacyRecovery();
	}

	private void loadWithLegacyRecovery() {
		VersionedConfig versionedConfig;

		try {
			byte[] sourceBytes = Files.readAllBytes(configPath);
			versionedConfig = readVersionedConfig(
				new String(sourceBytes, StandardCharsets.UTF_8),
				sourceBytes);
			if (versionedConfig.future()) {
				rejectFutureConfig(versionedConfig.configVersion());
				return;
			}

			config = deserializeConfig(versionedConfig.root());
			config.validate();
			publishProfile();
			saveProtection = SaveProtection.NONE;
			if (versionedConfig.migrated()) {
				beginMigration(versionedConfig);
			}
		} catch (Exception failure) {
			config = createDefaultConfig();
			publishProfile();
			saveProtection = SaveProtection.NONE;

			// Legacy recovery is a normal save; already-saved defaults may be unchanged.
			SaveResult result = saveResult(false, true);
			logRecoveryFailure(failure, result == SaveResult.WRITTEN ? "defaults-written" : "defaults-in-memory");
			return;
		}

		config.validate();
		publishProfile();
		if (!versionedConfig.migrated()) savedModel = snapshotModel();
		logLoadedConfig();
	}

	private void loadWithClientRecovery() {
		byte @Nullable [] originalBytes = null;

		try {
			originalBytes = Files.readAllBytes(configPath);
			String serialized = new String(originalBytes, StandardCharsets.UTF_8);
			VersionedConfig versionedConfig = readVersionedConfig(stripRecoveryHeader(serialized), originalBytes);
			if (versionedConfig.future()) {
				rejectFutureConfig(versionedConfig.configVersion());
				return;
			}

			config = deserializeConfig(versionedConfig.root());
			config.validate();
			publishProfile();
			saveProtection = SaveProtection.NONE;
			if (versionedConfig.migrated()) {
				beginMigration(versionedConfig);
			} else {
				savedModel = snapshotModel();
			}
			logLoadedConfig();
		} catch (Exception failure) {
			recoverClientConfig(originalBytes, failure);
		}
	}

	private void recoverClientConfig(byte @Nullable [] originalBytes, Exception failure) {
		pendingMigration = null;
		savedModel = null;
		String reason = safeReason(failure);

		BackupResult backup = backupOriginal(originalBytes);
		config = createDefaultConfig();
		publishProfile();

		if (backup.failure() != null) {
			saveProtection = SaveProtection.INVALID_FILE;
			logRecoveryFailure(failure, "defaults-in-memory");
			logFailure(Level.WARN, "config-io", "backup-failed-original-protected",
				"PingForIt could not back up the invalid configuration file, so the original file remains protected and PingForIt is using defaults in memory.",
				null,
				backup.failure());
			return;
		}

		String header = recoveryHeader(reason, backup.path());
		try {
			writeConfig(true, header, null);
			saveProtection = SaveProtection.NONE;
			logRecoveryFailure(failure, "defaults-written");
			runtime.logger().atDetailed().report(Level.INFO, "config-recovery", "recovered",
				"PingForIt replaced the invalid configuration file with defaults after backing up the original.",
				() -> "type=" + configType.getSimpleName() + " path=" + configPath + " backup=" + backup.path(), null);
		} catch (Exception writeFailure) {
			saveProtection = SaveProtection.INVALID_FILE;
			logRecoveryFailure(failure, "defaults-in-memory");
			logFailure(Level.WARN, "config-io", "reset-write-failed-backup-retained",
				"PingForIt could not write the reset configuration file; the original file remains protected and the backup is available.",
				() -> "backup=" + backup.path(),
				writeFailure);
		}
	}

	private T createDefaultConfig() {
		try {
			return configType.getDeclaredConstructor().newInstance();
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("creating default config failed", e);
		}
	}

	private T deserializeConfig(JsonElement root) {
		if (usesLegacyTransparentBlockToggle()) {
			// A handler running below the boundary still reads the old schema. Keep
			// a future-named raw member in the preservation base, not in the model.
			JsonObject modelRoot = root.getAsJsonObject().deepCopy();
			modelRoot.addProperty("markTransparentBlocks", !legacyTransparentBlockToggle(modelRoot));
			root = modelRoot;
		}
		T loaded = gson.fromJson(root, configType);
		if (loaded == null) {
			throw new IllegalStateException("config JSON is empty");
		}
		return loaded;
	}

	private JsonObject snapshotModel() {
		// Model equality includes nullable fields and map entries even when the file
		// serializer omits those null members.
		JsonElement serialized = documentGson.toJsonTree(config);
		if (!serialized.isJsonObject()) {
			throw new IllegalStateException("serialized config root is not an object");
		}
		return serialized.getAsJsonObject();
	}

	private boolean matchesSavedModel() {
		@Nullable JsonObject baseline = savedModel;
		if (baseline == null) return false;
		JsonObject model;
		try {
			model = snapshotModel();
		} catch (RuntimeException failure) {
			// Let onUpdate run before the actual serialization reports a failure:
			// it may also repair the value that prevented the comparison.
			return false;
		}
		return sameModel(baseline, model);
	}

	private static boolean sameModel(JsonElement previous, JsonElement current) {
		if (previous.isJsonObject() && current.isJsonObject()) {
			JsonObject before = previous.getAsJsonObject();
			JsonObject after = current.getAsJsonObject();
			if (before.size() != after.size()) return false;
			for (var entry : before.entrySet()) {
				@Nullable JsonElement value = after.get(entry.getKey());
				if (value == null || !sameModel(entry.getValue(), value)) return false;
			}
			return true;
		}
		if (previous.isJsonArray() && current.isJsonArray()) {
			JsonArray before = previous.getAsJsonArray();
			JsonArray after = current.getAsJsonArray();
			if (before.size() != after.size()) return false;
			for (int index = 0; index < before.size(); index++) {
				if (!sameModel(before.get(index), after.get(index))) return false;
			}
			return true;
		}
		if (previous.isJsonPrimitive() && previous.getAsJsonPrimitive().isNumber()) {
			// Gson's numeric equality can lose precision through double rounding.
			return current.isJsonPrimitive() && current.getAsJsonPrimitive().isNumber()
				&& previous.getAsString().equals(current.getAsString());
		}
		return previous.equals(current);
	}

	private String serializeConfig(JsonObject model, @Nullable JsonElement rootToPreserve) {
		JsonObject serialized = gson.toJsonTree(model).getAsJsonObject();

		if (configType == ClientConfig.class) {
			removeKeys(serialized, REMOVED_CLIENT_PRESENTATION_KEYS);
		}
		if (usesLegacyTransparentBlockToggle()) {
			projectLegacyTransparentBlockToggle(serialized, rootToPreserve);
		}

		if (rootToPreserve != null) {
			if (!rootToPreserve.isJsonObject()) {
				throw new IllegalStateException("migration root is not an object");
			}

			var merged = rootToPreserve.getAsJsonObject().deepCopy();
			for (var entry : serialized.entrySet()) {
				if (configType == ClientConfig.class && entry.getKey().equals("monitorMetrics")
					&& merged.has("monitorMetrics") && merged.get("monitorMetrics").isJsonObject()
					&& entry.getValue().isJsonObject()) {
					mergeMonitorMetricMembers(merged.getAsJsonObject("monitorMetrics"), entry.getValue().getAsJsonObject());
					continue;
				}
				if (configType == ServerConfig.class && entry.getKey().equals("inventory")
					&& merged.has("inventory") && merged.get("inventory").isJsonObject()
					&& entry.getValue().isJsonObject()) {
					mergeInventoryMembers(merged.getAsJsonObject("inventory"), entry.getValue().getAsJsonObject());
					continue;
				}
				if (configType == ClientConfig.class && entry.getKey().equals("spatialSelector")
					&& merged.has(entry.getKey()) && merged.get(entry.getKey()).isJsonObject()
					&& entry.getValue().isJsonObject()) {
					// Additive selector fields replace only their own entries. Keep unknown
					// nested preferences in the guarded migration preservation base.
					JsonObject selector = merged.getAsJsonObject(entry.getKey());
					for (var preference : entry.getValue().getAsJsonObject().entrySet()) {
						selector.add(preference.getKey(), preference.getValue());
					}
					continue;
				}
				merged.add(entry.getKey(), entry.getValue());
			}
			serialized = merged;
		}

		if (configType == ClientConfig.class
			&& modVersion.compareTo(ConfigVersionUpdater.SPATIAL_SELECTOR_INTRODUCED_VERSION) >= 0) {
			// Even a preservation-base merge must not resurrect retired radius keys.
			ConfigVersionUpdater.removeLegacyWheelRadii(serialized);
		}
		if (configType == ClientConfig.class
			&& modVersion.compareTo(ConfigVersionUpdater.WHEEL_TIMEOUT_REMOVED_VERSION) >= 0) {
			ConfigVersionUpdater.removeLegacyWheelTimeout(serialized);
		}
		if (configType == ClientConfig.class
			&& modVersion.compareTo(ConfigVersionUpdater.MARK_TRANSPARENT_BLOCKS_INTRODUCED_VERSION) >= 0) {
			ConfigVersionUpdater.removeLegacyTransparentBlockToggle(serialized);
		}

		JsonElement marker = new com.google.gson.JsonPrimitive(modVersion.originalVersion());
		serialized.add(ConfigVersionUpdater.VERSION_KEY, marker);
		return documentGson.toJson(serialized);
	}

	/** Selector-local preservation for guarded writeback, including unknown IDs and object members. */
	private static void mergeMonitorMetricMembers(JsonObject preserved, JsonObject known) {
		@Nullable JsonElement previous = preserved.get("overrides");
		if (previous != null && previous.isJsonObject()) {
			// Sparse defaults must remove stale known overrides rather than let a
			// preservation base restore a previously disabled summary preference.
			JsonObject overrides = previous.getAsJsonObject();
			for (Metric metric : Metric.all()) overrides.remove(metric.id());
			for (var entry : known.getAsJsonObject("overrides").entrySet()) {
				overrides.add(entry.getKey(), entry.getValue());
			}
		} else {
			preserved.add("overrides", known.get("overrides"));
		}
	}

	/** Inventory-local preservation for guarded shape writeback, including unknown nested members. */
	private static void mergeInventoryMembers(JsonObject preserved, JsonObject known) {
		for (var entry : known.entrySet()) {
			@Nullable JsonElement previous = preserved.get(entry.getKey());
			if (previous != null && previous.isJsonObject() && entry.getValue().isJsonObject()) {
				mergeInventoryMembers(previous.getAsJsonObject(), entry.getValue().getAsJsonObject());
			} else {
				preserved.add(entry.getKey(), entry.getValue());
			}
		}
	}

	private boolean usesLegacyTransparentBlockToggle() {
		return configType == ClientConfig.class
			&& modVersion.compareTo(ConfigVersionUpdater.MARK_TRANSPARENT_BLOCKS_INTRODUCED_VERSION) < 0;
	}

	private boolean legacyTransparentBlockToggle(JsonObject root) {
		// Use the existing Gson boolean adapter, including its invalid-type errors.
		return Boolean.TRUE.equals(gson.fromJson(root.get("passThroughTransparentBlocks"), Boolean.class));
	}

	private void projectLegacyTransparentBlockToggle(JsonObject serialized, @Nullable JsonElement rootToPreserve) {
		boolean passThrough = !serialized.get("markTransparentBlocks").getAsBoolean();
		serialized.remove("markTransparentBlocks");
		if (rootToPreserve != null && rootToPreserve.isJsonObject()) {
			JsonObject preserved = rootToPreserve.getAsJsonObject();
			if (preserved.has("passThroughTransparentBlocks")
				&& legacyTransparentBlockToggle(preserved) == passThrough) {
				// Let the guarded merge retain an unchanged legacy raw value. Omitting
				// the future key above likewise leaves any pre-existing unknown one alone.
				return;
			}
		}
		// Fresh files, ordinary saves and pending edits must persist the model's
		// actual selection effect without prematurely introducing the future key.
		serialized.addProperty("passThroughTransparentBlocks", passThrough);
	}

	private VersionedConfig readVersionedConfig(String serialized, byte[] sourceBytes) {
		JsonElement parsed = JsonParser.parseString(serialized);
		if (!parsed.isJsonObject()) {
			throw new IllegalStateException("config JSON root is not an object");
		}

		var root = parsed.getAsJsonObject();
		String rawConfigVersion = ConfigVersionUpdater.requireVersion(root);
		PingForItVersion configVersion = PingForItVersion.parse(rawConfigVersion);
		int comparison = configVersion.compareTo(modVersion);
		if (comparison == 0) {
			@Nullable String shapeUpdate = normalizeRawShape(root);
			return new VersionedConfig(
				root,
				configVersion,
				shapeUpdate != null,
				false,
				shapeUpdate == null ? List.of() : List.of(shapeUpdate),
				sourceBytes);
		}

		runtime.logger().atDetailed().report(Level.INFO, "config-version", "mismatch",
			"PingForIt found that the configuration file version differs from the running mod version.",
			() -> "type=" + configType.getSimpleName() + " path=" + configPath + " configVersion=" + configVersion + " modVersion=" + modVersion,
			null);

		if (comparison > 0) {
			return new VersionedConfig(root, configVersion, false, true, List.of(), sourceBytes);
		}

		ConfigVersionUpdater.MigrationResult migration =
			ConfigVersionUpdater.update(root, configType, configVersion, modVersion);
		@Nullable String shapeUpdate = normalizeRawShape(migration.root());
		List<String> updates = shapeUpdate == null
			? migration.updates()
			: appendedUpdate(migration.updates(), shapeUpdate);
		return new VersionedConfig(
			migration.root(),
			configVersion,
			true,
			false,
			updates,
			sourceBytes);
	}

	private static final List<String> REMOVED_CLIENT_PRESENTATION_KEYS =
		List.of("presentationReceive", "presentationDisplay");
	private static final String LEGACY_CLIENT_PING_SIZE_KEY = "pingSize";
	private static final @Unmodifiable List<String> CLIENT_MARKER_SCALE_KEYS = List.of(
		"pingIconScale",
		"pingTargetTextScale",
		"pingDistanceTextScale",
		"pingExtraTextScale",
		"pingAuthorLabelScale");
	private static final List<String> LEGACY_FLAT_PRESENTATION_KEYS =
		List.of("white", "black", "whitelistOnly");
	private static final String LEGACY_DIRECTION_INDICATOR_VISIBLE_KEY = "directionIndicatorVisible";
	private static final String DIRECTION_INDICATOR_POSITION_KEY = "directionIndicatorPosition";

	/**
	 * Same-version raw-shape and preference reconciliation. Only exact obsolete
	 * shapes or explicitly conflicting client preferences are rewritten:
	 * the legacy flat server policy is copied to every target type
	 * when the new map is absent, the new map wins and drops the flat keys when
	 * present, the old memory scalar becomes an explicit finite limit, the
	 * removed client presentation keys are stripped, the retired direction-
	 * indicator visibility boolean becomes its position enum, with a present
	 * position key authoritative, and a retired ping percentage becomes the
	 * independent exact marker scales. A future or unrecognized shape is
	 * preserved for the version guard, and no unrelated user data is touched.
	 * Returns a non-null description only when the raw root changed, so an
	 * untouched file is never rewritten. Client gesture reconciliation also uses
	 * this preservation base and changed-source guard.
	 */
	private @Nullable String normalizeRawShape(JsonObject root) {
		if (configType == ServerConfig.class) {
			@Nullable String presentationUpdate = normalizeServerPresentationShape(root);
			boolean memoryChanged = normalizePendingMemoryShape(root);
			if (!memoryChanged) return presentationUpdate;
			String memoryUpdate = "inventory: scalar pending memory normalized to explicit finite limit";
			return presentationUpdate == null ? memoryUpdate : presentationUpdate + "; " + memoryUpdate;
		}

		if (configType == ClientConfig.class) {
			List<String> updates = new ArrayList<>();
			for (String key : REMOVED_CLIENT_PRESENTATION_KEYS) {
				if (root.remove(key) != null) updates.add("removed obsolete " + key);
			}
			@Nullable String directionUpdate = normalizeLegacyDirectionIndicatorPosition(root);
			if (directionUpdate != null) updates.add(directionUpdate);
			@Nullable String pingSizeUpdate = normalizeLegacyClientPingSize(root);
			if (pingSizeUpdate != null) updates.add(pingSizeUpdate);
			// Reconcile only an explicit conflicting pair, through the same guarded
			// writeback as other normalization. Future/protected files never reach it.
			if (isTrue(root.get("longPressCompatibilityMode")) && root.has("spatialSelector")
				&& root.get("spatialSelector").isJsonObject()) {
				JsonObject selector = root.getAsJsonObject("spatialSelector");
				if (isTrue(selector.get("gestureSkipHoldEnabled"))) {
					selector.addProperty("gestureSkipHoldEnabled", false);
					updates.add("spatialSelector.gestureSkipHoldEnabled disabled under longPressCompatibilityMode");
				}
			}
			// Compatibility mode owns a real zero angle, not a display-only mask.
			// Normalize absent, null and non-zero raw values so a same-version load
			// persists the same invariant the setters and validation enforce. A
			// string that the typed double reader accepts (including "NaN") is
			// normalized too; an undecodable value stays for typed recovery.
			if (isTrue(root.get("longPressCompatibilityMode"))) {
				@Nullable JsonElement angle = root.get("doubleClickDangerAngleDegrees");
				@Nullable Double decoded = decodedDouble(angle);
				if (angle == null || angle.isJsonNull() || (decoded != null && decoded != 0.0)) {
					root.addProperty("doubleClickDangerAngleDegrees", 0.0);
					updates.add("doubleClickDangerAngleDegrees set to zero under longPressCompatibilityMode");
				}
			}
			// Left-click wheel modes only allow Free inventory interaction. Reconcile only
			// an explicit conflicting Full Mapping member, through the same guarded writeback.
			@Nullable String wheelModeUpdate = normalizeWheelControlInventoryConflict(root);
			if (wheelModeUpdate != null) updates.add(wheelModeUpdate);
			return updates.isEmpty() ? null : "client: " + String.join("; ", updates);
		}

		return null;
	}

	/**
	 * Clears only an explicit left-click mode paired with an explicit Full Mapping
	 * inventory interaction. Unknown, missing and future-version shapes keep their
	 * existing handling and protection.
	 */
	private @Nullable String normalizeWheelControlInventoryConflict(@NotNull JsonObject root) {
		@Nullable JsonElement selectorElement = root.get("spatialSelector");
		if (selectorElement == null || !selectorElement.isJsonObject()) return null;
		@NotNull JsonObject selector = selectorElement.getAsJsonObject();
		@Nullable JsonElement modeElement = selector.get("wheelControlMode");
		if (!isString(modeElement)) return null;
		// Use the same Gson enum decoder as typed loading so accepted spellings stay aligned.
		@Nullable WheelControlMode mode = gson.fromJson(modeElement, WheelControlMode.class);
		if (mode == null || !mode.usesWheelClick()) return null;
		@Nullable JsonElement interactionElement = selector.get("inventoryInteractionMode");
		if (!isString(interactionElement)) return null;
		@Nullable InventoryInteractionMode interaction =
			gson.fromJson(interactionElement, InventoryInteractionMode.class);
		if (interaction != InventoryInteractionMode.FULL_MAPPING) return null;
		selector.addProperty("inventoryInteractionMode", InventoryInteractionMode.FREE.name());
		return "spatialSelector.inventoryInteractionMode forced to FREE under " + mode.name();
	}

	/**
	 * Translates the retired visibility boolean to the position enum. A present
	 * position member is authoritative even when its value is {@code null} or an
	 * unknown name that typed validation recovers to the enum default; the old
	 * member is only decoded when the new member is absent. Keep the existing
	 * Gson boolean semantics for the old form, including its string handling and
	 * invalid-type errors, so malformed legacy data still reaches invalid-file
	 * recovery rather than being silently coerced.
	 */
	private @Nullable String normalizeLegacyDirectionIndicatorPosition(JsonObject root) {
		@Nullable JsonElement legacy = root.get(LEGACY_DIRECTION_INDICATOR_VISIBLE_KEY);
		if (legacy == null) return null;

		if (root.has(DIRECTION_INDICATOR_POSITION_KEY)) {
			root.remove(LEGACY_DIRECTION_INDICATOR_VISIBLE_KEY);
			return "obsolete directionIndicatorVisible removed; directionIndicatorPosition retained";
		}

		// The old default was visible, so an absent/null value becomes SCREEN_EDGE.
		@Nullable Boolean visible = gson.fromJson(legacy, Boolean.class);
		DirectionIndicatorPosition position = Boolean.FALSE.equals(visible)
			? DirectionIndicatorPosition.OFF
			: DirectionIndicatorPosition.SCREEN_EDGE;
		root.addProperty(DIRECTION_INDICATOR_POSITION_KEY, position.name());
		root.remove(LEGACY_DIRECTION_INDICATOR_VISIBLE_KEY);
		return "directionIndicatorVisible migrated to directionIndicatorPosition";
	}

	/** Convert the raw percentage before validation, without applying the retired percent bounds. */
	private static @Nullable String normalizeLegacyClientPingSize(JsonObject root) {
		@Nullable JsonElement legacy = root.remove(LEGACY_CLIENT_PING_SIZE_KEY);
		if (legacy == null) return null;
		@Unmodifiable List<String> missing = CLIENT_MARKER_SCALE_KEYS.stream().filter(key -> !root.has(key)).toList();
		if (missing.isEmpty()) {
			return "obsolete pingSize removed; all marker scale keys already present";
		}

		JsonElement multiplier = legacy;
		if (legacy.isJsonPrimitive() && !legacy.getAsJsonPrimitive().isBoolean()) {
			try {
				// The legacy integer reader also accepted quoted numbers.
				multiplier = new JsonPrimitive(legacy.getAsBigDecimal().scaleByPowerOfTen(-2));
			} catch (NumberFormatException | ArithmeticException invalid) {
				// Let typed loading handle malformed input or clamp an underflowing decimal.
			}
		}
		for (String key : missing) root.add(key, multiplier);
		return (legacy.isJsonNull() ? "removed null pingSize; defaulted " : "converted pingSize percentage to ")
			+ String.join(", ", missing);
	}

	/** Only the former memory scalar is accepted; other IntLimit fields still require objects. */
	private static boolean normalizePendingMemoryShape(JsonObject root) {
		@Nullable JsonElement inventory = root.get("inventory");
		if (inventory == null || !inventory.isJsonObject()) return false;
		JsonObject settings = inventory.getAsJsonObject();
		@Nullable JsonElement memory = settings.get("pendingMemoryMiB");
		if (!isIntegralNumber(memory)) return false;
		JsonObject limit = new JsonObject();
		limit.addProperty("unlimited", false);
		limit.add("value", memory);
		settings.add("pendingMemoryMiB", limit);
		return true;
	}

	private static boolean isTrue(JsonElement value) {
		return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
	}

	/**
	 * Mirrors the typed Gson double reader for a present primitive: a JSON number
	 * uses its numeric value, while a string uses {@link Double#parseDouble}.
	 * Returns null when the value cannot be decoded as a double.
	 */
	private static @Nullable Double decodedDouble(@Nullable JsonElement value) {
		if (value == null || !value.isJsonPrimitive()) return null;
		var primitive = value.getAsJsonPrimitive();
		if (primitive.isNumber()) {
			try {
				return primitive.getAsDouble();
			} catch (RuntimeException failure) {
				return null;
			}
		}
		if (primitive.isString()) {
			try {
				return Double.parseDouble(primitive.getAsString());
			} catch (NumberFormatException failure) {
				return null;
			}
		}
		return null;
	}

	private @Nullable String normalizeServerPresentationShape(JsonObject root) {
		JsonElement presentationElement = root.get("presentation");
		if (presentationElement == null) {
			return null;
		}

		if (!presentationElement.isJsonObject()) {
			// A malformed security-sensitive policy object must fail closed instead of
			// failing the whole config into a reset that allows every field. The new
			// deny state wins over any legacy shape because the whole object is replaced.
			root.add("presentation", failClosedPresentation());
			reportSecurityPolicyNormalization("global", PresentationSettings.TARGET_TYPE_IDS.size());
			return "presentation: malformed policy object replaced with deny-all target types";
		}

		JsonObject presentation = presentationElement.getAsJsonObject();
		boolean changed = false;
		boolean globalDeny = false;
		boolean malformedGlobalShape = false;
		int malformedTargetTypes = 0;

		JsonElement targetTypesElement = presentation.get("targetTypes");
		if (targetTypesElement != null) {
			if (targetTypesElement.isJsonObject()) {
				TargetTypeNormalization normalization =
					normalizeTargetTypeRules(targetTypesElement.getAsJsonObject());
				malformedTargetTypes = normalization.malformedCount();
				JsonObject normalized = normalization.rules();
				if (!normalized.equals(targetTypesElement)) {
					presentation.add("targetTypes", normalized);
					changed = true;
				}
			} else {
				// The malformed new map is authoritative over the legacy flat keys: it is
				// replaced by an explicit deny-all map for every existing target type so a
				// same-version and an older-version load both stay fail closed.
				presentation.add("targetTypes", failClosedTargetTypes());
				changed = true;
				malformedGlobalShape = true;
			}
			changed |= removeKeys(presentation, LEGACY_FLAT_PRESENTATION_KEYS);
		} else if (presentation.has("white") || presentation.has("black") || presentation.has("whitelistOnly")) {
			boolean validFlat = validFlatRuleShape(presentation);
			presentation.add("targetTypes", validFlat ? flatRuleCopies(presentation) : failClosedTargetTypes());
			removeKeys(presentation, LEGACY_FLAT_PRESENTATION_KEYS);
			changed = true;
			malformedGlobalShape |= !validFlat;
		}

		JsonElement permissionElement = presentation.get("permissionLevels");
		if (permissionElement != null) {
			if (permissionElement.isJsonObject()) {
				JsonObject sanitized = sanitizeIntegralMap(permissionElement.getAsJsonObject());
				if (!sanitized.equals(permissionElement)) {
					presentation.add("permissionLevels", sanitized);
					changed = true;
					globalDeny = true;
				}
			} else {
				// A malformed global permission structure denies every target type
				// durably instead of reaching the reset-to-allow recovery path.
				presentation.remove("permissionLevels");
				changed = true;
				globalDeny = true;
			}
		}

		JsonElement intervalsElement = presentation.get("updateIntervals");
		if (intervalsElement != null) {
			if (intervalsElement.isJsonObject()) {
				JsonObject sanitized = sanitizeIntegralMap(intervalsElement.getAsJsonObject());
				if (!sanitized.equals(intervalsElement)) {
					presentation.add("updateIntervals", sanitized);
					changed = true;
				}
			} else {
				// Interval overrides are non-security: a malformed shape degrades to
				// "no overrides" through the existing skip/default validation.
				presentation.remove("updateIntervals");
				changed = true;
			}
		}

		changed |= removeNonIntegral(presentation, "minUpdateIntervalTicks");
		changed |= removeNonIntegral(presentation, "scanBudget");

		if (globalDeny) {
			presentation.add("targetTypes", failClosedTargetTypes());
			changed = true;
		}

		if (malformedGlobalShape || globalDeny) {
			reportSecurityPolicyNormalization("global", PresentationSettings.TARGET_TYPE_IDS.size());
		} else if (malformedTargetTypes > 0) {
			reportSecurityPolicyNormalization("target-type", malformedTargetTypes);
		}

		return changed ? "presentation: security-sensitive shapes normalized fail closed" : null;
	}

	private void reportSecurityPolicyNormalization(String scope, int count) {
		runtime.logger().atNormal().site("config-policy").warn(
			"PingForIt replaced malformed security-sensitive presentation policy shapes with deny-all rules (scope={}, targetTypes={}).",
			SafeDiagnosticValue.code(scope),
			SafeDiagnosticValue.number(count));
	}

	private static TargetTypeNormalization normalizeTargetTypeRules(JsonObject raw) {
		JsonObject normalized = new JsonObject();
		int malformed = 0;
		for (String id : PresentationSettings.TARGET_TYPE_IDS) {
			JsonElement entry = raw.get(id);
			if (entry == null) {
				// A missing type entry keeps its documented deny-all outcome without
				// turning ordinary default absence into a security-policy warning.
				normalized.add(id, denyAllRule());
				continue;
			}
			if (!entry.isJsonObject() || !validRuleShape(entry.getAsJsonObject())) {
				// A present but non-object or partially mistyped type rule is an actual
				// malformed policy denial and fails closed for that type.
				normalized.add(id, denyAllRule());
				malformed++;
				continue;
			}
			normalized.add(id, entry.deepCopy());
		}
		return new TargetTypeNormalization(normalized, malformed);
	}

	private record TargetTypeNormalization(JsonObject rules, int malformedCount) {}

	private static JsonObject flatRuleCopies(JsonObject presentation) {
		JsonObject targetTypes = new JsonObject();
		for (String id : PresentationSettings.TARGET_TYPE_IDS) {
			JsonObject rules = new JsonObject();
			copyIfPresent(presentation, "white", rules);
			copyIfPresent(presentation, "black", rules);
			copyIfPresent(presentation, "whitelistOnly", rules);
			targetTypes.add(id, rules);
		}
		return targetTypes;
	}

	private static boolean validFlatRuleShape(JsonObject presentation) {
		return validStringArrayMember(presentation, "white")
			&& validStringArrayMember(presentation, "black")
			&& validBooleanMember(presentation, "whitelistOnly");
	}

	private static boolean validRuleShape(JsonObject rule) {
		return validStringArrayMember(rule, "white")
			&& validStringArrayMember(rule, "black")
			&& validBooleanMember(rule, "whitelistOnly")
			&& validChildBlackMember(rule);
	}

	/**
	 * A present {@code childBlack} member must be an array of addressable nested
	 * adapter/field/record-path references; a missing member keeps the model's
	 * semantic default. Any malformed, duplicate, empty-path, or over-capacity
	 * entry fails the whole rule shape closed, so the target type is replaced by
	 * the durable deny-all rule instead of silently discarding the security
	 * member and leaving the type allowed.
	 */
	private static boolean validChildBlackMember(JsonObject rule) {
		JsonElement value = rule.get("childBlack");
		if (value == null) return true;
		if (!value.isJsonArray()) return false;
		JsonArray array = value.getAsJsonArray();
		if (array.size() > PresentationSettings.MAX_CHILD_BLACK_REFS) return false;
		HashSet<PresentationPropertyRef> unique = new HashSet<>();
		for (JsonElement element : array) {
			PresentationPropertyRef ref = parseChildDenyRef(element);
			if (ref == null || ref.isRoot() || !unique.add(ref)) return false;
		}
		return true;
	}

	/** A well-formed reference object, or null when any part is mistyped or invalid. */
	private static PresentationPropertyRef parseChildDenyRef(JsonElement element) {
		if (element == null || !element.isJsonObject()) return null;
		JsonObject object = element.getAsJsonObject();
		JsonElement adapterId = object.get("adapterId");
		JsonElement fieldId = object.get("fieldId");
		JsonElement recordPath = object.get("recordPath");
		if (!isString(adapterId) || !isString(fieldId) || recordPath == null || !recordPath.isJsonArray()) return null;
		List<String> keys = new ArrayList<>();
		for (JsonElement key : recordPath.getAsJsonArray()) {
			if (!isString(key)) return null;
			keys.add(key.getAsString());
		}
		try {
			return new PresentationPropertyRef(adapterId.getAsString(), fieldId.getAsString(), keys);
		} catch (RuntimeException ex) {
			return null;
		}
	}

	private static boolean isString(JsonElement element) {
		return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString();
	}

	/** A present member must have the exact JSON type; a missing member keeps the documented default. */
	private static boolean validStringArrayMember(JsonObject object, String key) {
		JsonElement value = object.get(key);
		if (value == null) return true;
		if (!value.isJsonArray()) return false;
		for (JsonElement element : value.getAsJsonArray()) {
			if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) return false;
		}
		return true;
	}

	private static boolean validBooleanMember(JsonObject object, String key) {
		JsonElement value = object.get(key);
		if (value == null) return true;
		return value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean();
	}

	/** Keeps only entries whose value deserializes to an int without coercion or overflow. */
	private static JsonObject sanitizeIntegralMap(JsonObject raw) {
		JsonObject sanitized = new JsonObject();
		for (var entry : raw.entrySet()) {
			if (isIntegralNumber(entry.getValue())) sanitized.add(entry.getKey(), entry.getValue());
		}
		return sanitized;
	}

	private static boolean removeNonIntegral(JsonObject object, String key) {
		JsonElement value = object.get(key);
		if (value == null) return false;
		if (isIntegralNumber(value)) return false;
		object.remove(key);
		return true;
	}

	private static boolean isIntegralNumber(@Nullable JsonElement element) {
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) return false;
		BigDecimal value;
		try {
			value = element.getAsBigDecimal();
		} catch (RuntimeException ex) {
			return false;
		}
		return value.stripTrailingZeros().scale() <= 0
			&& value.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) >= 0
			&& value.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) <= 0;
	}

	private static JsonObject failClosedPresentation() {
		JsonObject presentation = new JsonObject();
		presentation.add("targetTypes", failClosedTargetTypes());
		return presentation;
	}

	private static JsonObject failClosedTargetTypes() {
		JsonObject targetTypes = new JsonObject();
		for (String id : PresentationSettings.TARGET_TYPE_IDS) {
			targetTypes.add(id, denyAllRule());
		}
		return targetTypes;
	}

	private static JsonObject denyAllRule() {
		JsonObject rules = new JsonObject();
		rules.add("white", new JsonArray());
		JsonArray black = new JsonArray();
		black.add("*:*");
		rules.add("black", black);
		rules.addProperty("whitelistOnly", true);
		return rules;
	}

	private static void copyIfPresent(JsonObject source, String key, JsonObject target) {
		JsonElement value = source.get(key);
		if (value != null) {
			target.add(key, value.deepCopy());
		}
	}

	private static boolean removeKeys(JsonObject root, List<String> keys) {
		boolean removed = false;
		for (String key : keys) {
			removed |= root.remove(key) != null;
		}
		return removed;
	}

	private static List<String> appendedUpdate(List<String> updates, String update) {
		List<String> merged = new java.util.ArrayList<>(updates);
		merged.add(update);
		return List.copyOf(merged);
	}

	private void rejectFutureConfig(PingForItVersion configVersion) {
		savedModel = null;
		config = createDefaultConfig();
		publishProfile();
		saveProtection = SaveProtection.FUTURE_VERSION;
		runtime.logger().atNormal().site("config-future-version")
			.event(Level.WARN, "The configuration file is from a newer PingForIt version, so PingForIt is using defaults in memory (original preserved).");
	}

	private void beginMigration(VersionedConfig versionedConfig) {
		savedModel = null;
		PendingMigration migration = new PendingMigration(versionedConfig.root(), versionedConfig.configVersion(),
			versionedConfig.migrationUpdates(), versionedConfig.sourceBytes());
		pendingMigration = migration;
		savePendingMigration(migration, true);
	}

	private boolean savePendingMigration(PendingMigration confirmedMigration, boolean invokeUpdate) {
		if (!ensurePendingMigrationSourceCurrent(confirmedMigration)) {
			return false;
		}

		try {
			writeConfig(invokeUpdate, "", confirmedMigration.root());
		} catch (Exception failure) {
			logFailure("migration-write",
				"PingForIt could not write the migrated configuration to disk; the valid loaded configuration remains in memory and a later save will retry.",
				() -> "configVersion=" + confirmedMigration.configVersion()
					+ " modVersion=" + modVersion,
				failure);
			return false;
		}

		pendingMigration = null;
		publishProfile();
		runtime.logger().atDetailed().report(Level.INFO, "config-migration", "applied",
			"PingForIt applied the configuration migration and wrote the migrated configuration file.",
			() -> "type=" + configType.getSimpleName() + " path=" + configPath
				+ " configVersion=" + confirmedMigration.configVersion()
				+ " modVersion=" + modVersion + " updates=" + String.join(", ", confirmedMigration.updates()),
			null);
		return true;
	}

	private boolean ensurePendingMigrationSourceCurrent(PendingMigration migration) {
		byte[] currentBytes;
		try {
			currentBytes = Files.readAllBytes(configPath);
		} catch (Exception failure) {
			logFailure("migration-source-read",
				"PingForIt could not read the configuration file to verify the pending migration, so it will discard the pending migration and reload the current file.",
				null, failure);
			return discardStalePendingMigration("the config file could not be read");
		}

		if (!Arrays.equals(migration.sourceBytes(), currentBytes)) {
			return discardStalePendingMigration("the config file bytes changed on disk");
		}
		return true;
	}

	private boolean discardStalePendingMigration(String reason) {
		pendingMigration = null;
		runtime.logger().atDetailed().report(Level.DEBUG, "config-migration", "source-changed",
			"PingForIt discarded the pending configuration migration because the source file changed or could not be read, and it will reload the current file.",
			() -> "path=" + configPath + " reason=" + reason,
			null);
		load();
		return false;
	}

	private void logLoadedConfig() {
		if (pendingMigration == null) {
			runtime.logger().atDetailed().report(Level.INFO, "config-load", "loaded",
				"PingForIt loaded the configuration file successfully.",
				() -> "type=" + configType.getSimpleName() + " path=" + configPath, null);
			return;
		}

		runtime.logger().atDetailed().report(Level.DEBUG, "config-migration", "write-pending",
			"PingForIt loaded the migrated configuration in memory, but writing it back to disk is still pending.",
			() -> "path=" + configPath, null);
	}

	private void writeConfig(boolean invokeUpdate, String header, @Nullable JsonElement rootToPreserve) throws Exception {
		if (invokeUpdate) config.onUpdate();
		JsonObject model = snapshotModel();
		atomicConfigWriter.write(configPath, header + serializeConfig(model, rootToPreserve));
		savedModel = model;
	}

	private static void writeAtomically(Path configPath, String serialized) throws IOException {
		Path parent = configPath.toAbsolutePath().normalize().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}

		Path temporaryPath = Files.createTempFile(
			parent == null ? Path.of(".").toAbsolutePath().normalize() : parent,
			(configPath.getFileName() == null ? "config" : configPath.getFileName().toString()) + ".",
			".tmp");
		try {
			Files.writeString(
				temporaryPath,
				serialized + System.lineSeparator(),
				StandardCharsets.UTF_8,
				StandardOpenOption.TRUNCATE_EXISTING,
				StandardOpenOption.WRITE);

			try {
				Files.move(
					temporaryPath,
					configPath,
					StandardCopyOption.ATOMIC_MOVE,
					StandardCopyOption.REPLACE_EXISTING);
			} catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
				Files.move(
					temporaryPath,
					configPath,
					StandardCopyOption.REPLACE_EXISTING);
			}
		} finally {
			Files.deleteIfExists(temporaryPath);
		}
	}

	private BackupResult backupOriginal(byte @Nullable [] originalBytes) {
		Path backupPath = uniqueSibling(".broken-" + UUID.randomUUID() + ".bak");

		try {
			backupWriter.write(configPath, backupPath, originalBytes);
			if (!Files.exists(backupPath)) {
				throw new IOException("backup file was not created");
			}
			if (originalBytes != null && !Arrays.equals(originalBytes, Files.readAllBytes(backupPath))) {
				throw new IOException("backup bytes did not match the original");
			}
			return new BackupResult(backupPath, null);
		} catch (Exception failure) {
			try {
				Files.deleteIfExists(backupPath);
			} catch (IOException cleanupFailure) {
				runtime.logger().atDebug().report(Level.DEBUG, "config-backup-cleanup", "cleanup-failed",
					"PingForIt could not remove the incomplete backup file after a backup failure.",
					() -> "type=" + configType.getSimpleName() + " path=" + backupPath, cleanupFailure);
			}
			return new BackupResult(null, failure);
		}
	}

	private Path uniqueSibling(String suffix) {
		return uniqueSibling(configPath, suffix);
	}

	private static Path uniqueSibling(Path configPath, String suffix) {
		Path absolutePath = configPath.toAbsolutePath().normalize();
		Path parent = absolutePath.getParent();
		String fileName = absolutePath.getFileName() == null ? "config" : absolutePath.getFileName().toString();
		return (parent == null ? Path.of(fileName + suffix) : parent.resolve(fileName + suffix));
	}

	private static String recoveryHeader(String reason, Path backupPath) {
		String backup = backupPath == null
			? "unavailable (backup failed; original preserved)"
			: backupPath.toAbsolutePath().normalize().toString();
		return "// Previous config had an error." + System.lineSeparator()
			+ "// Error reason: " + sanitizeComment(reason) + System.lineSeparator()
			+ "// Backup file: " + sanitizeComment(backup) + System.lineSeparator();
	}

	private static String stripRecoveryHeader(String serialized) {
		String[] lines = serialized.split("\\R", 4);
		if (lines.length >= 4
			&& "// Previous config had an error.".equals(lines[0])
			&& lines[1].startsWith("// Error reason: ")
			&& lines[2].startsWith("// Backup file: ")) {
			return lines[3];
		}
		return serialized;
	}

	private static String safeReason(Throwable failure) {
		if (failure instanceof ConfigValidationException validationFailure) {
			return sanitizeComment(validationFailure.safeSummary());
		}

		return parserOrIoReason(failure);
	}

	private void logFailure(
		String operation,
		String sentence,
		@Nullable Supplier<@Nullable String> context,
		@Nullable Throwable failure
	) {
		Level severity = operation.equals("load") ? Level.ERROR : Level.WARN;
		logFailure(severity, "config-io", operation + "-failed", sentence, context, failure);
	}

	private void logFailure(
		Level severity,
		String site,
		String handling,
		String sentence,
		@Nullable Supplier<@Nullable String> context,
		@Nullable Throwable failure
	) {
		runtime.logger().atNormal().report(severity, site, handling, sentence,
			() -> {
				String prefix = "type=" + configType.getSimpleName() + " path=" + configPath;
				@Nullable String extra = context == null ? null : context.get();
				return extra == null || extra.isEmpty() ? prefix : prefix + " " + extra;
			}, failure);
	}

	private void logRecoveryFailure(Throwable failure, String handling) {
		String sentence = handling.equals("defaults-written")
			? "PingForIt could not load the configuration file, so it replaced the file with defaults."
			: "PingForIt could not load the configuration file, so it is using defaults in memory instead.";
		logFailure(Level.ERROR, "config-load", handling, sentence, null, failure);
	}

	private void publishProfile() {
		runtime.publish(config);
	}

	private static String parserOrIoReason(Throwable failure) {
		if (hasCause(failure, JsonIOException.class)
			|| (hasCause(failure, IOException.class) && !hasCause(failure, JsonParseException.class))) {
			return "I/O failure";
		}
		if (hasCause(failure, JsonParseException.class) || hasCause(failure, IllegalStateException.class)) {
			return "parser failure";
		}
		return "configuration load failure";
	}

	private static boolean hasCause(Throwable failure, Class<? extends Throwable> type) {
		Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
		Throwable current = failure;

		while (current != null && visited.add(current)) {
			if (type.isInstance(current)) {
				return true;
			}

			try {
				current = current.getCause();
			} catch (Throwable ignored) {
				return false;
			}
		}

		return false;
	}

	private static String sanitizeComment(String value) {
		StringBuilder sanitized = new StringBuilder();

		for (int offset = 0; offset < value.length() && sanitized.length() < 240; offset++) {
			char character = value.charAt(offset);
			if (Character.isISOControl(character) || character == '\u2028' || character == '\u2029') {
				sanitized.append(' ');
			} else {
				sanitized.append(character);
			}
		}

		return sanitized.toString().isBlank() ? "unknown" : sanitized.toString();
	}

	private record BackupResult(@Nullable Path path, @Nullable Exception failure) {}

	private record VersionedConfig(
		JsonElement root,
		PingForItVersion configVersion,
		boolean migrated,
		boolean future,
		List<String> migrationUpdates,
		byte[] sourceBytes) {
		private VersionedConfig {
			sourceBytes = sourceBytes.clone();
		}
	}

	private record PendingMigration(
		JsonElement root,
		PingForItVersion configVersion,
		List<String> updates,
		byte[] sourceBytes) {
		private PendingMigration {
			sourceBytes = sourceBytes.clone();
		}
	}

	private enum SaveResult {
		WRITTEN(true),
		UNCHANGED(true),
		FAILED(false),
		PROTECTED(false);

		private final boolean successful;

		SaveResult(boolean successful) {
			this.successful = successful;
		}

		private boolean successful() {
			return successful;
		}
	}

	private enum SaveProtection {
		NONE("none"),
		INVALID_FILE("invalid config recovery failed"),
		FUTURE_VERSION("future config version");

		private final String description;

		SaveProtection(String description) {
			this.description = description;
		}
	}

	private static void writeBackupFile(Path source, Path backupPath, byte[] originalBytes) throws IOException {
		if (originalBytes != null) {
			Files.write(
				backupPath,
				originalBytes,
				StandardOpenOption.CREATE_NEW,
				StandardOpenOption.WRITE);
		} else {
			Files.copy(source, backupPath, StandardCopyOption.COPY_ATTRIBUTES);
		}
	}
}

@FunctionalInterface
interface BackupWriter {
	void write(Path source, Path backupPath, byte[] originalBytes) throws Exception;
}

@FunctionalInterface
interface AtomicConfigWriter {
	void write(Path configPath, String serialized) throws Exception;
}
