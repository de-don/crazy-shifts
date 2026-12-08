package io.github.dedon.crazyshifts.mixin;

import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(BlockBehaviour.class)
public interface BlockBehaviourAccessor {
	@Mutable
	@Accessor("explosionResistance")
	float getExplosionResistance();

	@Mutable
	@Accessor("explosionResistance")
	void setExplosionResistance(float value);

	@Mutable
	@Accessor("friction")
	float getFriction();

	@Mutable
	@Accessor("friction")
	void setFriction(float value);

	@Mutable
	@Accessor("speedFactor")
	float getSpeedFactor();

	@Mutable
	@Accessor("speedFactor")
	void setSpeedFactor(float value);

	@Mutable
	@Accessor("jumpFactor")
	float getJumpFactor();

	@Mutable
	@Accessor("jumpFactor")
	void setJumpFactor(float value);
}
