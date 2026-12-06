package traffic.model;

import java.util.Objects;

/** Package-private argument checks shared by the model classes. */
final class Checks {
    private Checks() { }

    /** Returns {@code value} if it is non-null and non-blank; throws NullPointerException / IllegalArgumentException otherwise. */
    static String id(String value, String what) {
        Objects.requireNonNull(value, what);
        if (value.isBlank()) {
            throw new IllegalArgumentException(what + " must not be blank");
        }
        return value;
    }

    /** Returns {@code value} if it is strictly positive; throws IllegalArgumentException otherwise. */
    static int positive(int value, String what) {
        if (value <= 0) {
            throw new IllegalArgumentException(what + " must be > 0, got " + value);
        }
        return value;
    }
}
