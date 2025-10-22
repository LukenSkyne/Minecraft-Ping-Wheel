package nx.pingwheel.common.screen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.network.chat.Component;

import java.util.List;

final class CustomOptionsList extends ContainerObjectSelectionList<CustomOptionsList.Row> {

	private static final int MIN_SIDE_MARGIN = 12;
	private static final int SCROLLBAR_GAP = 4;

	private static final int ROW_GAP = 3;
	private static final int COLUMN_GAP = 10;
	private static final int ROW_HEIGHT = Button.DEFAULT_HEIGHT + ROW_GAP;
	private static final int MAX_ROW_WIDTH = 2 * Button.DEFAULT_WIDTH + COLUMN_GAP;

	private static final int TEXT_FIELD_BORDER = 1;

	CustomOptionsList(Minecraft minecraft, HeaderAndFooterLayout layout) {
		super(minecraft, layout.getWidth(), layout.getContentHeight(), layout.getHeaderHeight(), ROW_HEIGHT);
	}

	@Override
	public int getRowWidth() {
		return Math.min(MAX_ROW_WIDTH, this.width - 2 * MIN_SIDE_MARGIN);
	}

	@Override
	public int getRowLeft() {
		return (this.width - getRowWidth()) / 2;
	}

	@Override
	protected int getScrollbarPosition() {
		return getRowRight() + SCROLLBAR_GAP;
	}

	void addHeader(Component title) {
		final var font = this.minecraft.font;
		addEntry(new Row(new StringWidget(getRowLeft(), 0, getRowWidth(), font.lineHeight, title, font).alignLeft()));
	}

	private int getColumnWidth() {
		return (getRowWidth() - COLUMN_GAP) / 2;
	}

	void addSmall(OptionInstance<?> option) {
		addEntry(new Row(option.createButton(this.minecraft.options, getRowLeft(), 0, getColumnWidth())));
	}

	void addSmall(OptionInstance<?> first, OptionInstance<?> second) {
		final int columnWidth = getColumnWidth();
		final var left = first.createButton(this.minecraft.options, getRowLeft(), 0, columnWidth);
		final var right = second.createButton(this.minecraft.options, getRowRight() - columnWidth, 0, columnWidth);
		addEntry(new Row(left, right));
	}

	EditBox addTextField(Component label) {
		final int left = getRowLeft() + TEXT_FIELD_BORDER;
		final int width = getColumnWidth() - 2 * TEXT_FIELD_BORDER;
		final var field = new EditBox(this.minecraft.font, left, 0, width, Button.DEFAULT_HEIGHT, label);
		addEntry(new Row(field));

		return field;
	}

	static final class Row extends ContainerObjectSelectionList.Entry<Row> {

		private final List<AbstractWidget> widgets;

		Row(AbstractWidget... widgets) {
			this.widgets = List.of(widgets);
		}

		@Override
		public List<AbstractWidget> children() {
			return this.widgets;
		}

		@Override
		public List<AbstractWidget> narratables() {
			return this.widgets;
		}

		@Override
		public void render(GuiGraphics ctx, int index, int top, int left, int width, int height, int mouseX, int mouseY, boolean hovered, float delta) {
			for (var widget : this.widgets) {
				widget.setY(top + Math.max(0, height - widget.getHeight()));
				widget.render(ctx, mouseX, mouseY, delta);
			}
		}
	}
}
