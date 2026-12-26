package keystrokesmod.utility.render;

import lombok.Getter;
import org.apache.commons.lang3.StringUtils;

import java.util.function.Function;

import static java.lang.Math.pow;
import static java.lang.Math.sin;

/**
 * Shared easing curves for the client animation framework.
 * Each function maps progress t in [0, 1] to an eased value.
 */
@Getter
public enum Easing {
    LINEAR(x -> x),
    SMOOTHSTEP(x -> x * x * (3.0 - 2.0 * x)),
    EASE_IN_QUAD(x -> x * x),
    EASE_OUT_QUAD(x -> x * (2.0 - x)),
    EASE_IN_OUT_QUAD(x -> x < 0.5 ? 2.0 * x * x : -1.0 + (4.0 - 2.0 * x) * x),
    EASE_IN_CUBIC(x -> x * x * x),
    EASE_OUT_CUBIC(x -> (--x) * x * x + 1.0),
    EASE_IN_OUT_CUBIC(x -> x < 0.5 ? 4.0 * x * x * x : (x - 1.0) * (2.0 * x - 2.0) * (2.0 * x - 2.0) + 1.0),
    EASE_IN_QUART(x -> x * x * x * x),
    EASE_OUT_QUART(x -> 1.0 - (--x) * x * x * x),
    EASE_IN_OUT_QUART(x -> x < 0.5 ? 8.0 * x * x * x * x : 1.0 - 8.0 * (--x) * x * x * x),
    EASE_IN_QUINT(x -> x * x * x * x * x),
    EASE_OUT_QUINT(x -> 1.0 + (--x) * x * x * x * x),
    EASE_IN_OUT_QUINT(x -> x < 0.5 ? 16.0 * x * x * x * x * x : 1.0 + 16.0 * (--x) * x * x * x * x),
    EASE_IN_SINE(x -> 1.0 - Math.cos(x * Math.PI / 2.0)),
    EASE_OUT_SINE(x -> sin(x * Math.PI / 2.0)),
    EASE_IN_OUT_SINE(x -> -(Math.cos(Math.PI * x) - 1.0) / 2.0),
    EASE_IN_EXPO(x -> x == 0 ? 0.0 : pow(2.0, 10.0 * x - 10.0)),
    EASE_OUT_EXPO(x -> x == 1 ? 1.0 : 1.0 - pow(2.0, -10.0 * x)),
    EASE_IN_OUT_EXPO(x -> x == 0 ? 0.0 : x == 1 ? 1.0 : x < 0.5 ? pow(2.0, 20.0 * x - 10.0) / 2.0 : (2.0 - pow(2.0, -20.0 * x + 10.0)) / 2.0),
    EASE_IN_CIRC(x -> 1.0 - Math.sqrt(Math.max(0.0, 1.0 - x * x))),
    EASE_OUT_CIRC(x -> Math.sqrt(Math.max(0.0, 1.0 - (--x) * x))),
    EASE_IN_OUT_CIRC(x -> x < 0.5
            ? (1.0 - Math.sqrt(Math.max(0.0, 1.0 - 4.0 * x * x))) / 2.0
            : (Math.sqrt(Math.max(0.0, 1.0 - 4.0 * (x - 1.0) * x)) + 1.0) / 2.0),
    SIGMOID(x -> 1.0 / (1.0 + Math.exp(-x))),
    EASE_OUT_ELASTIC(x -> x == 0 ? 0.0 : x == 1 ? 1.0 : pow(2.0, -10.0 * x) * sin((x * 10.0 - 0.75) * ((2.0 * Math.PI) / 3.0)) * 0.5 + 1.0),
    EASE_IN_BACK(x -> (1.70158 + 1.0) * x * x * x - 1.70158 * x * x),
    EASE_OUT_BACK(x -> 1.0 + 2.70158 * pow(x - 1.0, 3.0) + 1.70158 * pow(x - 1.0, 2.0)),
    SPRING_OUT(x -> {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        return 1.0 - Math.exp(-6.5 * x) * Math.cos(10.0 * x);
    }),
    SPRING_IN_OUT(x -> {
        if (x <= 0.0) return 0.0;
        if (x >= 1.0) return 1.0;
        double s = x * x * (3.0 - 2.0 * x);
        return s + Math.sin(x * Math.PI * 2.0) * Math.exp(-4.0 * x) * 0.08;
    }),
    DECELERATE(x -> 1.0 - ((x - 1.0) * (x - 1.0)));

    private final Function<Double, Double> function;

    Easing(final Function<Double, Double> function) {
        this.function = function;
    }

    @Override
    public String toString() {
        return StringUtils.capitalize(super.toString().toLowerCase().replace("_", " "));
    }
}
