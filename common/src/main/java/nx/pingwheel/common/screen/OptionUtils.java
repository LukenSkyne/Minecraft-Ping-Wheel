package nx.pingwheel.common.screen;

import com.mojang.serialization.Codec;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import static nx.pingwheel.common.CommonClient.Game;

@NotNullByDefault
public class OptionUtils {
	private OptionUtils() {}

	public static OptionInstance<Integer> ofInt(String key, int min, int max, int step, Function<Integer, Component> formatter, Supplier<Integer> getter, Consumer<Integer> setter) {
		return ofInt(key, min, max, step, formatter, null, getter, setter);
	}

	public static OptionInstance<Integer> ofInt(String key, int min, int max, int step, Function<Integer, Component> formatter, @Nullable Supplier<Component> tooltipSupplier, Supplier<Integer> getter, Consumer<Integer> setter) {
		final int minimumIndex = min / step;
		final int maximumIndex = max / step;
		return new OptionInstance<>(
			key,
			tooltipSupplier == null
				? OptionInstance.noTooltip()
				: (value) -> Tooltip.create(tooltipSupplier.get()),
			(optionText, value) -> formatter.apply(getter.get()),
			steppedIntSliderValues(minimumIndex, maximumIndex, step),
			Codec.intRange(min, max),
			getter.get(),
			setter
		);
	}

	private static OptionInstance.SliderableValueSet<Integer> steppedIntSliderValues(int minimumIndex, int maximumIndex, int step) {
		var indices = new OptionInstance.IntRange(minimumIndex, maximumIndex);
		IntFunction<Integer> fromIndex = index -> index * step;
		ToIntFunction<Integer> toIndex = value -> nearestStop(value, step, minimumIndex, maximumIndex);
		var values = indices.xmap(fromIndex, toIndex);
		return new ForwardingIntSliderValues(values) {
			@Override
			public Function<OptionInstance<Integer>, AbstractWidget> createButton(OptionInstance.TooltipSupplier<Integer> tooltip,
				Options options, int x, int y, int width, Consumer<Integer> changed) {
				return option -> {
					var widgetValues = new ForwardingIntSliderValues(values) {
						@Override
						public Integer fromSliderValue(double position) {
							int index = indices.fromSliderValue(position);
							Integer current = option.get();
							// Let the native equality check skip the edit without resetting the raw handle position.
							return index == toIndex.applyAsInt(current) ? current : fromIndex.apply(index);
						}
					};
					return widgetValues.createButton(tooltip, options, x, y, width, changed).apply(option);
				};
			}
		};
	}

	private static class ForwardingIntSliderValues implements OptionInstance.SliderableValueSet<Integer> {
		private final OptionInstance.SliderableValueSet<Integer> delegate;

		private ForwardingIntSliderValues(OptionInstance.SliderableValueSet<Integer> delegate) {
			this.delegate = delegate;
		}

		@Override
		public double toSliderValue(Integer value) {
			return delegate.toSliderValue(value);
		}

		@Override
		public Integer fromSliderValue(double position) {
			return delegate.fromSliderValue(position);
		}

		@Override
		public Optional<Integer> validateValue(Integer value) {
			return delegate.validateValue(value);
		}

		@Override
		public Codec<Integer> codec() {
			return delegate.codec();
		}

		@Override
		public boolean applyValueImmediately() {
			return delegate.applyValueImmediately();
		}
	}

	public static OptionInstance<Float> ofFloat(String key, float min, float max, float step, Function<Float, Component> formatter, Supplier<Float> getter, Consumer<Float> setter) {
		return ofFloat(key, min, max, step, formatter, null, getter, setter);
	}

	public static OptionInstance<Float> ofFloat(String key, float min, float max, float step, Function<Float, Component> formatter,
		@Nullable Supplier<Component> tooltipSupplier, Supplier<Float> getter, Consumer<Float> setter) {
		final int iMin = (int) (min / step);
		final int iMax = (int) (max / step);

		return new OptionInstance<>(
			key,
			tooltipSupplier == null ? OptionInstance.noTooltip() : value -> Tooltip.create(tooltipSupplier.get()),
			(optionText, value) -> formatter.apply(getter.get()),
			(new OptionInstance.IntRange(iMin, iMax))
				.xmap(
					(index) -> index * step,
					(value) -> nearestStop(value, step, iMin, iMax)),
			Codec.floatRange(min, max),
			getter.get(),
			setter
		);
	}

	/**
	 * Projects a stored integer onto the nearest handle stop so an off-stop or
	 * out-of-range value no longer sits on a lower stop or leaves the track.
	 * Half-way positive values round up; the stored value itself is untouched.
	 */
	private static int nearestStop(int value, int step, int minimumIndex, int maximumIndex) {
		final long index = Math.floorDiv(2L * value + step, 2L * step);
		return Math.clamp(index, minimumIndex, maximumIndex);
	}

	/** Projects a stored float value onto the nearest handle stop with the same rules. */
	private static int nearestStop(float value, float step, int minimumIndex, int maximumIndex) {
		final long index = Math.round((double) value / (double) step);
		return Math.clamp(index, minimumIndex, maximumIndex);
	}

	public static OptionInstance<Boolean> ofBool(String key, Supplier<Boolean> getter, Consumer<Boolean> setter) {
		return ofBool(key, getter, setter, null);
	}

	/** A decimal preference on an exact slider grid, without float rounding in persistence. */
	public static OptionInstance<BigDecimal> ofDecimal(String key, BigDecimal min, BigDecimal max,
		BigDecimal step, Function<BigDecimal, Component> formatter, @Nullable Supplier<Component> tooltipSupplier,
		Supplier<BigDecimal> getter, Consumer<BigDecimal> setter) {
		int minimumIndex = min.divide(step).intValueExact();
		int maximumIndex = max.divide(step).intValueExact();
		return new OptionInstance<>(key,
			tooltipSupplier == null ? OptionInstance.noTooltip() : value -> Tooltip.create(tooltipSupplier.get()),
			(optionText, value) -> formatter.apply(getter.get()),
			new OptionInstance.IntRange(minimumIndex, maximumIndex).xmap(
				index -> step.multiply(BigDecimal.valueOf(index)),
				value -> value.divide(step, 0, RoundingMode.HALF_UP).intValueExact()),
			Codec.doubleRange(min.doubleValue(), max.doubleValue()).xmap(BigDecimal::valueOf, BigDecimal::doubleValue),
			getter.get(), setter);
	}

	/** Formats a grid value without float noise or a redundant trailing zero. */
	public static @NotNull String formatDecimal(@NotNull BigDecimal value) {
		@NotNull BigDecimal exact = value.stripTrailingZeros();
		// Keep tiny values readable in scientific notation instead of printing an unbounded run of zeros.
		if (exact.signum() != 0 && exact.doubleValue() == 0.0) return exact.toString();
		return exact.toPlainString();
	}

	/**
	 * Builds the complete localized {@code <setting name>: <value>} label for a
	 * decimal setting. Zero renders the supplied localized off value; non-zero
	 * renders the plain decimal value through the supplied unit.
	 */
	public static MutableComponent decimalSettingLabel(String settingKey, BigDecimal value,
		Component offValue, String unitKey) {
		Component rendered = value.signum() == 0
			? offValue
			: Component.translatable(unitKey, Component.literal(formatDecimal(value)));
		return Component.translatable(settingKey, rendered);
	}

	public static OptionInstance<Boolean> ofBool(String key, Supplier<Boolean> getter, Consumer<Boolean> setter, @Nullable Supplier<Component> tooltipSupplier) {
		return OptionInstance.createBoolean(
			key,
			tooltipSupplier == null
				? OptionInstance.noTooltip()
				: (value) -> Tooltip.create(tooltipSupplier.get()),
			getter.get(),
			setter
		);
	}

	/** Keep the native enum validator and change/save order without its cycling widget. */
	static <E extends Enum<E>> @NotNull SettingsChoice<@NotNull E> ofEnum(
		@NotNull String key, @NotNull Class<@NotNull E> enumClass,
		@NotNull Function<@NotNull E, @NotNull Component> formatter,
		@NotNull Function<@NotNull E, @NotNull Component> valueTooltipSupplier,
		@NotNull Supplier<@NotNull E> getter, @NotNull Consumer<@NotNull E> setter) {
		final @NotNull @Unmodifiable List<@NotNull E> choices = List.of(enumClass.getEnumConstants());
		final @NotNull Function<@NotNull E, @NotNull Tooltip> valueTooltip =
			value -> Tooltip.create(valueTooltipSupplier.apply(value));
		final @NotNull OptionInstance<@NotNull E> option = new OptionInstance<>(
			key,
			valueTooltip::apply,
			(optionText, value) -> formatter.apply(value),
			new OptionInstance.Enum<>(choices, Codec.STRING.xmap(
				name -> Enum.valueOf(enumClass, name),
				Enum::name
			)),
			getter.get(),
			setter
		);
		final @NotNull Component label = Component.translatable(key);
		final @NotNull Tooltip settingTooltip = Tooltip.create(Component.translatable(key + ".tooltip"));
		return new SettingsChoice<>(option::get, () -> choices, formatter,
			value -> CommonComponents.optionNameValue(label, formatter.apply(value)),
			settingTooltip, valueTooltip,
			value -> {
				option.set(value);
				Game.options.save();
			});
	}
}
