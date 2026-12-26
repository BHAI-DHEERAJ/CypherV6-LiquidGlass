package keystrokesmod.utility.render;

import keystrokesmod.module.impl.client.Gui;

/**
 * Shared frame-rate independent animation engine for the entire client.
 * Provides delta time, exponential smoothing, spring physics, and global speed scaling.
 */
public final class AnimationEngine {
    private static long lastFrameNanos = System.nanoTime();
    private static float deltaTime = 0.016f;
    private static float elapsedSeconds = 0.0f;

    private AnimationEngine() {
    }

    /** Call once per rendered frame (or lazily from helpers) to advance deltaTime. */
    public static void updateFrame() {
        final long now = System.nanoTime();
        final long diff = now - lastFrameNanos;
        lastFrameNanos = now;
        if (diff > 0L) {
            // Clamp to 0.1s to avoid massive jumps after lag spikes or alt-tabbing
            deltaTime = Math.min(0.1f, diff / 1_000_000_000.0f);
            elapsedSeconds += deltaTime;
        }
    }

    public static float getDeltaTime() {
        return deltaTime;
    }

    public static float getTime() {
        return elapsedSeconds;
    }

    /** Global animation speed multiplier driven by Gui.animationSpeed (default 1.0). */
    public static float getGlobalSpeed() {
        try {
            if (Gui.animationSpeed != null) {
                return (float) Math.max(0.25, Math.min(3.0, Gui.animationSpeed.getInput()));
            }
        } catch (NullPointerException ignored) {
        }
        return 1.0f;
    }

    /** Frame-rate independent exponential smoothing toward target. */
    public static float damp(float current, float target, float speed) {
        if (!Glass.animationsEnabled()) {
            return target;
        }
        final float dt = Math.max(0.001f, Math.min(0.05f, deltaTime));
        final float factor = 1.0f - (float) Math.exp(-speed * getGlobalSpeed() * dt);
        final float next = current + (target - current) * factor;
        return Math.abs(target - next) < 0.001f ? target : next;
    }

    /** Double overload of exponential damping. */
    public static double damp(double current, double target, double speed) {
        if (!Glass.animationsEnabled()) {
            return target;
        }
        final double dt = Math.max(0.001, Math.min(0.05, deltaTime));
        final double factor = 1.0 - Math.exp(-speed * getGlobalSpeed() * dt);
        final double next = current + (target - current) * factor;
        return Math.abs(target - next) < 0.0005 ? target : next;
    }

    public static float lerp(float a, float b, float t) {
        return a + (b - a) * clamp01(t);
    }

    public static double lerp(double a, double b, double t) {
        return a + (b - a) * Math.max(0.0, Math.min(1.0, t));
    }

    public static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(1f, v);
    }

    public static float smoothstep(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    /**
     * Stateful 1D damped spring value for fluid toggles, scales, and panels.
     */
    public static final class SpringValue {
        private float value;
        private float velocity;
        private final float stiffness;
        private final float damping;

        public SpringValue(float initialValue, float stiffness, float damping) {
            this.value = initialValue;
            this.velocity = 0f;
            this.stiffness = stiffness;
            this.damping = damping;
        }

        public float update(float target) {
            if (!Glass.animationsEnabled()) {
                value = target;
                velocity = 0f;
                return value;
            }
            final float dt = Math.max(0.001f, Math.min(0.04f, deltaTime)) * getGlobalSpeed();
            final float force = (target - value) * stiffness;
            final float accel = force - velocity * damping;
            velocity += accel * dt;
            value += velocity * dt;
            if (Math.abs(target - value) < 0.001f && Math.abs(velocity) < 0.001f) {
                value = target;
                velocity = 0f;
            }
            return value;
        }

        public float get() {
            return value;
        }

        public void setImmediate(float v) {
            this.value = v;
            this.velocity = 0f;
        }
    }
}
