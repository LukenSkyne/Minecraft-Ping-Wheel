package nx.pingwheel.common.integration;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class CustomClipContext extends ClipContext {

	public CustomClipContext(Vec3 from, Vec3 to, Entity cameraEntity, boolean hitTranslucent) {
		super(
			from,
			to,
			hitTranslucent ? Block.OUTLINE : Block.VISUAL,
			hitTranslucent ? Fluid.ANY : Fluid.NONE,
			cameraEntity
		);
	}

	@Override
	public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
		if (ModContext.HasCreate && state.hasBlockEntity()) {
			final var material = CreateWrapper.getCopycatMaterial(level.getBlockEntity(pos));

			if (material != null && super.getBlockShape(material, level, pos).isEmpty()) {
				return Shapes.empty();
			}
		}

		return super.getBlockShape(state, level, pos);
	}
}
