package com.nanatsu.nntz.mixin;

import com.nanatsu.nntz.NntzEntity;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Health anti-tamper: "true damage" mods (e.g. a maid's chaos book) write the health value straight into the synched data. This
 * refuses such a write on a ranked nntz being unless it comes from an allowed hit (see NntzEntity#nntz$blocksSyncedWrite).
 * {@code require = 0}: if the target ever changes the injection is skipped; the tick check in NntzEntity still undoes the write.
 */
@Mixin(SynchedEntityData.class)
public abstract class SynchedEntityDataMixin {
    @Shadow
    private net.minecraft.world.entity.Entity entity;

    @Inject(method = "set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;Z)V", at = @At("HEAD"), cancellable = true, require = 0)
    private <T> void nntz$guardHealth(EntityDataAccessor<T> accessor, T value, boolean force, CallbackInfo ci) {
        if (this.entity instanceof NntzEntity n && n.nntz$blocksSyncedWrite(accessor, value)) {
            ci.cancel();
        }
    }
}
