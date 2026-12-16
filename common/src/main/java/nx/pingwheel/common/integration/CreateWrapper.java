package nx.pingwheel.common.integration;

import com.simibubi.create.content.decoration.copycat.CopycatBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import static nx.pingwheel.common.Global.LOGGER;

public class CreateWrapper {
	private CreateWrapper() {}

	private static boolean incompatible = false;

	@Nullable
	public static BlockState getCopycatMaterial(BlockEntity entity) {
		if (!ModContext.HasCreate || incompatible) {
			return null;
		}

		try {
			if (entity instanceof CopycatBlockEntity copycat && copycat.hasCustomMaterial()) {
				return copycat.getMaterial();
			}
		} catch (LinkageError error) {
			incompatible = true;
			LOGGER.warn("Create Integration for Copycat Blocks is incompatible:", error);
		}

		return null;
	}
}
