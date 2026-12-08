package io.github.dedon.crazyshifts.mixin;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockBehaviour.BlockStateBase.class)
public interface BlockStateBaseAccessor {
	@Mutable
	@Accessor("destroySpeed")
	float getDestroySpeed();

	@Mutable
	@Accessor("destroySpeed")
	void setDestroySpeed(float value);
}
