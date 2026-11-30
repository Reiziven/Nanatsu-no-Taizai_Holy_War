package com.nanatsu.nntz.mixin;

import com.nanatsu.nntz.NntzDivine;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anchored beings (see NntzDivine) cannot be removed from the world: {@code Entity.setRemoved} is what every removal ends in
 * (discard, kill, other mods calling it directly), so it is cancelled here when the reason would destroy the entity.
 * Unloading with the chunk, dimension changes and a being slain by a SUPREME one are not affected.
 * <p>
 * {@code require = 0}: if this target ever changes, the mixin is skipped instead of stopping the game from starting
 * (the overrides inside NntzEntity still protect the being against everything that uses the normal API).
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
    @Inject(method = "setRemoved", at = @At("HEAD"), cancellable = true, require = 0)
    private void nntz$anchored(Entity.RemovalReason reason, CallbackInfo ci) {
        if (reason.shouldDestroy() && NntzDivine.blocksRemoval((Entity) (Object) this)) {
            ci.cancel();
        }
    }
}
