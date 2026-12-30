package dev.cinder.splash.mixin;

import net.minecraft.client.gl.ShaderProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Vanilla's ShaderProgram skips glUseProgram when it believes its program is
 * still the active GL program. The cinematic switches programs with raw GL, so
 * after restoring the caller's program it must also repair that cached id.
 */
@Mixin(ShaderProgram.class)
public interface ShaderProgramAccessor {
    @Accessor("activeProgramGlRef")
    static void cinder$setActiveProgramGlRef(int glRef) {
        throw new AssertionError("mixin accessor");
    }
}
