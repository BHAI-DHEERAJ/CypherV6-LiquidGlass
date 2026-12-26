package keystrokesmod.utility.render;

import lombok.Getter;
import lombok.Setter;

@Setter
@Getter
public class Animation {

    private Easing easing;
    private long duration;
    private long millis;
    private long startTime;

    private double startValue;
    private double destinationValue;
    private double value;
    private boolean finished;

    public Animation(final Easing easing, final long duration) {
        this.easing = easing;
        this.startTime = System.currentTimeMillis();
        this.duration = Math.max(1L, duration);
    }

    public Animation(final Easing easing, final long duration, final double initialValue) {
        this(easing, duration);
        this.startValue = initialValue;
        this.destinationValue = initialValue;
        this.value = initialValue;
        this.finished = true;
    }

    /**
     * Updates the animation toward destinationValue using the configured easing
     * and global animation speed multiplier.
     */
    public void run(final double destinationValue) {
        this.millis = System.currentTimeMillis();
        if (!Glass.animationsEnabled()) {
            this.startValue = destinationValue;
            this.destinationValue = destinationValue;
            this.value = destinationValue;
            this.finished = true;
            return;
        }

        if (this.destinationValue != destinationValue) {
            this.destinationValue = destinationValue;
            this.reset();
        } else {
            final long effectiveDuration = effectiveDuration();
            this.finished = (this.millis - this.startTime) >= effectiveDuration;
            if (this.finished) {
                this.value = destinationValue;
                return;
            }
        }

        final double progress = getProgress();
        final double eased = this.easing.getFunction().apply(progress);
        this.value = this.startValue + (this.destinationValue - this.startValue) * eased;
    }

    public float getFloat() {
        return (float) this.value;
    }

    public void setImmediate(final double value) {
        this.startValue = value;
        this.destinationValue = value;
        this.value = value;
        this.startTime = System.currentTimeMillis();
        this.finished = true;
    }

    private long effectiveDuration() {
        final float speed = Math.max(0.25f, AnimationEngine.getGlobalSpeed());
        return Math.max(1L, Math.round(this.duration / speed));
    }

    /**
     * Returns clamped animation progress in [0, 1].
     */
    public double getProgress() {
        final long elapsed = System.currentTimeMillis() - this.startTime;
        final double raw = (double) elapsed / (double) effectiveDuration();
        return Math.max(0.0, Math.min(1.0, raw));
    }

    public void reset() {
        this.startTime = System.currentTimeMillis();
        this.startValue = this.value;
        this.finished = false;
    }
}
