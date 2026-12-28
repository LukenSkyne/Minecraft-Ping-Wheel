package nx.pingwheel.common.render;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiGraphics;
import nx.pingwheel.common.client.marker.HudSource;
import nx.pingwheel.common.config.ClientConfig;
import nx.pingwheel.common.config.ClientConfigBounds;
import nx.pingwheel.common.domain.MarkerId;
import nx.pingwheel.common.domain.PingTypeCatalog;
import nx.pingwheel.common.domain.Target;
import nx.pingwheel.common.math.ScreenPos;
import nx.pingwheel.common.presentation.inventory.client.ClientInventory;
import nx.pingwheel.common.presentation.inventory.client.ClientItemDisplay;
import nx.pingwheel.common.network.InventoryS2CPacket;
import nx.pingwheel.common.render.MarkerHudFrame.TrackingRow;
import nx.pingwheel.common.render.MarkerHudLayout.NameLine;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.jetbrains.annotations.NotNullByDefault;

import static nx.pingwheel.common.CommonClient.Game;

/** Paint-only dedicated inventory annotations, alongside—not in—the SECTION provider. */
@NotNullByDefault
public final class InventoryTrackingRenderer {
	private static final PingTypeCatalog PING_TYPES = PingTypeCatalog.builtIn();
	private static final Pattern CONTROL = Pattern.compile("\\p{Cntrl}");

	private InventoryTrackingRenderer() {}
	@NotNullByDefault
	public record Line(nx.pingwheel.common.presentation.inventory.InventoryResourceKind resourceKind, String label, @Nullable Long count, @Nullable String pingType, @Nullable String statusKey,
		@Nullable String qualifierKey, boolean grey) {
		public Line(String label, @Nullable Long count, @Nullable String pingType, @Nullable String statusKey, @Nullable String qualifierKey, boolean grey) {
			this(nx.pingwheel.common.presentation.inventory.InventoryResourceKind.ITEM, label, count, pingType, statusKey, qualifierKey, grey);
		}
	}
	/** Only the primary supplies the projected point. Each tracking channel keeps its own rows and tint. */
	@NotNullByDefault
	public record MarkerLines(@NotNull MarkerId id, @NotNull Target target,
		double x, double y, float distanceFactor, boolean hasItemIcon,
		@NotNull @Unmodifiable List<@NotNull HudSource<@NotNull Line>> sources) {
		public MarkerLines {
			sources = sources.stream().filter(source -> !source.rows().isEmpty()).toList();
		}
	}
	public static @Unmodifiable List<Line> lines(ClientInventory.@Nullable Tracking tracking) {
		if (tracking == null || tracking.entries().isEmpty()) return List.of();
		var status = SpatialInventoryView.Status.fromName(tracking.status().name());
		List<Line> result = new ArrayList<>();
		for (var entry : tracking.entries()) {
			if (result.size() == ClientConfigBounds.MAX_TARGET_INFO_LINES) break;
			// The shared projection decodes the same server-bounded display value
			// and name policy the inventory list uses; a missing or malformed
			// value falls back to the registry translation key.
			String name = entry.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID
				? nx.pingwheel.common.presentation.inventory.client.ClientFluidDisplay.resolve(entry.itemId(), entry.label(), entry.displayJson()).name().getString()
				: ClientItemDisplay.resolve(entry.itemId(), entry.label(), entry.displayJson()).name().getString();
			String safe = CONTROL.matcher(name).replaceAll(" ").strip();
			if (safe.isEmpty()) continue;
			InventoryS2CPacket.@Nullable Status quality = entry.fallback() ? InventoryS2CPacket.Status.COMPONENT_TOO_LONG : entry.quality();
			var rowStatus = quality == null ? SpatialInventoryView.Status.READY : SpatialInventoryView.Status.fromName(quality.name());
			@Nullable String qualifier = rowStatus == SpatialInventoryView.Status.COMPONENT_TOO_LONG ? rowStatus.translationKey() : null;
			result.add(new Line(entry.resourceKind(), safe.substring(0, Math.min(64, safe.length())), entry.count() < 0 ? null : entry.count(), entry.itemPingType(), status.translationKey(), qualifier,
				tracking.grey() || status.grey() || rowStatus.grey()));
		}
		return List.copyOf(result);
	}
	/** Shorten descriptive fields only; the localized quantity is an indivisible semantic field. */
	static Component text(Line line) {
		String lifecycle = line.statusKey() == null ? "" : Component.translatable(line.statusKey()).getString();
		String qualifier = line.qualifierKey() == null ? "" : Component.translatable(line.qualifierKey()).getString();
		String name = shorten(line.label(), 64);
		// Resolve grammar with a placeholder, so annotations may put the item
		// before or after their phrase without treating any count digits as prose.
		String slot = "\u0001";
		String template = line.pingType() != null && PING_TYPES.findById(line.pingType()).isPresent()
			? Component.translatable("presentation.pingforit.type." + line.pingType() + ".phrase", slot).getString() : slot;
		String[] phrase = template.split(slot, -1);
		int copies = phrase.length - 1;
		if (copies == 0) { phrase = new String[] {"", ""}; copies = 1; }
		String suffix = suffix(lifecycle, qualifier);
		String item = itemCount(name, line);
		int phraseLength = String.join("", phrase).length();
		while (phraseLength + copies * item.length() + suffix.length() > 64 && !name.isEmpty()) {
			name = shorten(name, name.length() - 1);
			item = itemCount(name, line);
		}
		// Very long translations spend their remaining space on lifecycle and
		// identity labels before annotation wording. Never substring the item/count.
		int phraseBudget = Math.max(0, 64 - copies * item.length() - suffix.length());
		for (int i = 0; i < phrase.length; i++) {
			phrase[i] = shorten(phrase[i], phraseBudget);
			phraseBudget -= phrase[i].length();
		}
		int labelBudget = Math.max(0, 64 - copies * item.length() - String.join("", phrase).length());
		if (suffix.length() > labelBudget) {
			int labels = Math.max(0, labelBudget - (lifecycle.isEmpty() ? 0 : 3) - (qualifier.isEmpty() ? 0 : 3));
			int lifecycleBudget = Math.min(lifecycle.length(), Math.max(0, labels - (qualifier.isEmpty() ? 0 : 1)));
			qualifier = shorten(qualifier, labels - lifecycleBudget);
			lifecycle = shorten(lifecycle, lifecycleBudget);
			suffix = suffix(lifecycle, qualifier);
		}
		return Component.literal(String.join(item, phrase) + suffix);
	}
	private static String itemCount(String name, Line line) {
		if (line.count() == null) return name;
		return line.resourceKind() == nx.pingwheel.common.presentation.inventory.InventoryResourceKind.FLUID
			? Component.translatable("presentation.pingforit.format.fluid_amount", name,
				nx.pingwheel.common.presentation.inventory.client.InventoryQuantityFormat.quantity(line.resourceKind(), line.count())).getString()
			: Component.translatableWithFallback("presentation.pingforit.format.item_count", "%s × %s", name, Long.toString(line.count())).getString();
	}
	private static String suffix(String lifecycle, String qualifier) {
		return (lifecycle.isEmpty() ? "" : " — " + lifecycle) + (qualifier.isEmpty() ? "" : " — " + qualifier);
	}
	private static String shorten(String text, int limit) {
		return text.length() <= limit ? text : limit <= 0 ? "" : text.substring(0, limit - 1) + "…";
	}
	@NotNullByDefault
	private static final class DrawAttempt {
		String stage = "batch";
	}

	@NotNullByDefault
	private interface PoseScope extends AutoCloseable {
		@Override void close();
	}

	public static void draw(GuiGraphics graphics, MarkerHudFrame hud) {
		if (!hud.hasTrackingRows()) {
			InventoryTrackingDiagnostics.layoutFinished(false);
			return;
		}
		final MarkerHudLayout layout;
		final double framebufferScale;
		String stage = "config";
		try {
			var config = ClientConfig.HANDLER.getConfig();
			stage = "font";
			Font font = Objects.requireNonNull(Game.font);
			stage = "window";
			framebufferScale = Game.getWindow().getGuiScale();
			stage = "layout";
			layout = new MarkerHudLayout(config, font);
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			InventoryTrackingDiagnostics.layoutFailed(stage, failure);
			return;
		}
		draw(graphics, hud, layout, framebufferScale, CrosshairIndicatorBatch::submitMesh, CrosshairIndicatorBatch.NATIVE_DEPTH);
	}

	/** The batch owns implicit drains as well as the final submission. */
	static void draw(GuiGraphics graphics, MarkerHudFrame hud, MarkerHudLayout layout,
		double framebufferScale, CrosshairIndicatorBatch.MeshSubmitter submitMesh, CrosshairIndicatorBatch.DepthAccess depth) {
		var attempt = new DrawAttempt();
		var draw = new MarkerHudDraw(submitMesh, DrawContext::renderGuiItemModel);
		boolean drawn = false;
		try (var batch = new MarkerHudBatch(graphics, draw, depth)) {
			var context = new DrawContext(graphics, draw, framebufferScale, batch);
			for (@NotNull MarkerLines marker : hud.tracking) {
				@NotNull @Unmodifiable List<@NotNull TrackingRow> rows = hud.trackingRows(marker);
				if (rows.isEmpty()) continue;
				attempt.stage = "batch-submit";
				batch.beginSlot();
				drawn |= drawMarker(context, marker, hud, rows, layout, attempt);
			}
			attempt.stage = "batch-submit";
			batch.submit();
			attempt.stage = "cleanup";
		} catch (RuntimeException | LinkageError | AssertionError failure) {
			InventoryTrackingDiagnostics.drawFailed(draw.stage == MarkerHudDraw.Stage.SUBMIT ? "batch-submit" : attempt.stage, failure);
			throw failure;
		}
		if (drawn) InventoryTrackingDiagnostics.layoutFinished(true);
	}

	private static boolean drawMarker(@NotNull DrawContext context, @NotNull MarkerLines marker, @NotNull MarkerHudFrame hud,
		@NotNull @Unmodifiable List<@NotNull TrackingRow> rows, @NotNull MarkerHudLayout layout, @NotNull DrawAttempt attempt) {
		attempt.stage = "marker";
		var pose = context.getMatrices();
		pose.pushPose();
		boolean drawn = false;
		try (PoseScope pop = pose::popPose) {
			attempt.stage = "transform";
			pose.translate(marker.x(), marker.y(), 0);
			pose.scale(marker.distanceFactor(), marker.distanceFactor(), 1);
			attempt.stage = "marker";
			// Tracking preparation already excluded behind-camera samples. Use this pass's own forward point.
			@NotNull ScreenPos point = new ScreenPos((float)marker.x(), (float)marker.y(), 1f);
			@NotNull NameLine name = layout.nameLine(context, point, marker.distanceFactor(),
				hud.trackingItem(marker), hud.hasItemCount(marker));
			int firstRow = hud.firstTrackingRow(marker);
			for (int index = 0; index < rows.size(); index++) {
				int row = firstRow + index;
				@NotNull TrackingRow tracking = rows.get(index);
				@NotNull Line line = tracking.line();
				final Component text;
				final RenderColorPolicy.LabelColor color;
				String stage = "component";
				try {
					text = text(line);
					stage = "color";
					color = hud.contentText(tracking.markerArgb(), line.grey());
				} catch (RuntimeException | LinkageError | AssertionError failure) {
					InventoryTrackingDiagnostics.labelFailed(row, stage, failure);
					continue;
				}
				attempt.stage = "label-draw";
				drawn |= context.renderLabel(layout.font, text, layout.extraY(row, name),
					layout.extraTextScale, null, color, failure -> InventoryTrackingDiagnostics.labelFailed(row, "measure", failure));
			}
			attempt.stage = "cleanup";
		}
		return drawn;
	}
}
