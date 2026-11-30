package com.nanatsu.nntz.client;

import com.nanatsu.nntz.NntzAura;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.util.Mth;

/**
 * Slow blinking star: fades in, blinks 1-3 times while it floats, fades out. Always full bright, so it also reads in
 * the dark. Colour / size / motion come packed in the addParticle "speed" arguments (see NntzParticles.TWINKLE).
 */
public class NntzTwinkleParticle extends TextureSheetParticle {
    private final int mode;
    private final float baseSize;
    private final float baseAlpha;
    private final float blinks;
    private final float phase;
    private final float swayPhase;
    private final float swayAmp;

    protected NntzTwinkleParticle(ClientLevel level, double x, double y, double z, int rgb, float size, int mode, SpriteSet sprites) {
        super(level, x, y, z);
        this.pickSprite(sprites);
        this.mode = mode;
        this.hasPhysics = false;
        this.gravity = 0.0F;
        this.setColor(((rgb >> 16) & 255) / 255.0F, ((rgb >> 8) & 255) / 255.0F, (rgb & 255) / 255.0F);

        boolean still = mode == NntzAura.STILL;
        this.lifetime = still ? 28 + this.random.nextInt(8) : 50 + this.random.nextInt(45);
        this.baseSize = size;
        this.quadSize = size;
        this.baseAlpha = still ? 0.55F : 0.9F;
        this.blinks = still ? 1.0F : 1.5F + this.random.nextFloat() * 1.5F;
        this.phase = this.random.nextFloat();
        this.swayPhase = this.random.nextFloat() * Mth.TWO_PI;
        this.swayAmp = still ? 0.0F : 0.0012F + this.random.nextFloat() * 0.0016F;
        this.xd = 0.0D;
        this.zd = 0.0D;
        this.yd = switch (mode) {
            case NntzAura.RISE -> 0.010D + this.random.nextDouble() * 0.008D;
            case NntzAura.DRIFT -> 0.002D + this.random.nextDouble() * 0.004D;
            case NntzAura.FALL -> -(0.006D + this.random.nextDouble() * 0.006D);
            default -> 0.0D;
        };
        this.alpha = 0.0F; // starts invisible, no pop-in
    }

    @Override
    public void tick() {
        this.xo = this.x;
        this.yo = this.y;
        this.zo = this.z;
        if (this.age++ >= this.lifetime) {
            this.remove();
            return;
        }
        float t = (float) this.age / (float) this.lifetime;
        float envelope = Math.min(Mth.clamp(t / 0.22F, 0.0F, 1.0F), Mth.clamp((1.0F - t) / 0.35F, 0.0F, 1.0F));
        envelope = envelope * envelope * (3.0F - 2.0F * envelope);                 // smoothstep fade in / out
        float blink = 0.5F + 0.5F * Mth.sin(Mth.TWO_PI * (t * this.blinks + this.phase)); // 0..1, slow
        this.alpha = this.baseAlpha * envelope * (0.35F + 0.65F * blink);          // never fully off mid-life
        this.quadSize = this.baseSize * (0.75F + 0.35F * blink) * (0.7F + 0.3F * envelope);
        this.move(Mth.sin(this.age * 0.09F + this.swayPhase) * this.swayAmp, this.yd,
                Mth.cos(this.age * 0.07F + this.swayPhase) * this.swayAmp);
    }

    @Override
    protected int getLightColor(float partialTick) {
        return LightTexture.FULL_BRIGHT;
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;

        public Provider(SpriteSet sprites) {
            this.sprites = sprites;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level, double x, double y, double z,
                                       double xSpeed, double ySpeed, double zSpeed) {
            return new NntzTwinkleParticle(level, x, y, z, (int) xSpeed, (float) ySpeed, (int) zSpeed, this.sprites);
        }
    }
}
