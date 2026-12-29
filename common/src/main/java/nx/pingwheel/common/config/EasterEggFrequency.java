package nx.pingwheel.common.config;

import org.jetbrains.annotations.NotNullByDefault;

@NotNullByDefault
public enum EasterEggFrequency {
	OFF(0),
	SELDOM(1),
	MORE_OFTEN(25),
	REALLY(1_500),
	_DEBUG_FORCE_ALWAYS(10_000);

	private final int chancePerTenThousand;

	EasterEggFrequency(int chancePerTenThousand) {
		this.chancePerTenThousand = chancePerTenThousand;
	}

	public int chancePerTenThousand() {
		return chancePerTenThousand;
	}
}
