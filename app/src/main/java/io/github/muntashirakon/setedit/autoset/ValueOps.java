package io.github.muntashirakon.setedit.autoset;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** How a watched value is compared, and how a value to set is worked out. No Android code, so it is unit tested. */
public final class ValueOps {
    /** Number comparisons, in spinner order. */
    public static final String[] COMPARES = {"==", "!=", ">", ">=", "<", "<="};

    private static final int CACHE_SIZE = 64;
    /** Rules are evaluated on every app switch; compile each pattern once. Invalid patterns map to null. */
    private static final Map<String, Pattern> sPatterns = new LinkedHashMap<String, Pattern>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Pattern> eldest) {
            return size() > CACHE_SIZE;
        }
    };

    private ValueOps() {
    }

    /**
     * Whether a watched value fits a condition. A missing key ({@code actual == null}) matches nothing.
     *
     * @param mode     {@link Rule#MATCH_EQUALS}, {@link Rule#MATCH_REGEX} or {@link Rule#MATCH_NUMBER}
     * @param compare  one of {@link #COMPARES}; used by number mode only
     * @param expected the text, the pattern (found anywhere in the value) or the number
     */
    public static boolean matches(@NonNull String mode, @NonNull String compare, @NonNull String expected,
                                  @Nullable String actual) {
        if (actual == null) return false;
        switch (mode) {
            case Rule.MATCH_REGEX: {
                Pattern pattern = pattern(expected);
                return pattern != null && pattern.matcher(actual).find();
            }
            case Rule.MATCH_NUMBER: {
                BigDecimal want = number(expected);
                BigDecimal have = number(actual);
                if (want == null || have == null) return false;
                int c = have.compareTo(want);
                switch (compare) {
                    case "!=":
                        return c != 0;
                    case ">":
                        return c > 0;
                    case ">=":
                        return c >= 0;
                    case "<":
                        return c < 0;
                    case "<=":
                        return c <= 0;
                    default:
                        return c == 0;
                }
            }
            default:
                return expected.equals(actual);
        }
    }

    /**
     * The value a change gives its key, starting from {@code base}: the fixed value, or the result of the
     * find and replace. Null means leave the key alone: the key is missing, the pattern does not match or
     * is invalid.
     */
    @Nullable
    public static String resolve(@NonNull Rule.Change change, @Nullable String base) {
        if (!Rule.VALUE_REPLACE.equals(change.mode)) return change.value;
        if (base == null) return null;
        Pattern pattern = pattern(change.find);
        if (pattern == null) return null;
        Matcher matcher = pattern.matcher(base);
        if (!matcher.find()) return null;
        try {
            return matcher.replaceAll(change.value);
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return null; // bad $group or trailing backslash in the replacement
        }
    }

    /** What an interval rule writes now: null when there is nothing to write. */
    @Nullable
    public static String nextWrite(@NonNull Rule.Change change, @Nullable String current) {
        String value = resolve(change, current);
        return value == null || Objects.equals(value, current) ? null : value;
    }

    /** Null if the pattern compiles, otherwise the reason it does not. */
    @Nullable
    public static String patternError(@NonNull String regex) {
        try {
            Pattern.compile(regex);
            return null;
        } catch (PatternSyntaxException e) {
            return e.getDescription();
        }
    }

    /** Whether a replacement only refers to groups that {@code find} has. {@code find} must compile. */
    public static boolean replacementValid(@NonNull String find, @NonNull String replacement) {
        int groups = Pattern.compile(find).matcher("").groupCount();
        for (int i = 0; i < replacement.length(); ++i) {
            char c = replacement.charAt(i);
            if (c == '\\') {
                if (++i >= replacement.length()) return false;
            } else if (c == '$') {
                if (++i >= replacement.length()) return false;
                char next = replacement.charAt(i);
                if (next == '{') {
                    int end = replacement.indexOf('}', i);
                    if (end < 0) return false;
                    String name = replacement.substring(i + 1, end);
                    if (name.isEmpty() || !find.contains("(?<" + name + ">")) return false;
                    i = end;
                } else if (next >= '0' && next <= '9') {
                    if (next - '0' > groups) return false;
                } else {
                    return false;
                }
            }
        }
        return true;
    }

    /** The number in a value, or null. Surrounding spaces are allowed. */
    @Nullable
    public static BigDecimal number(@NonNull String text) {
        try {
            return new BigDecimal(text.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    @Nullable
    private static Pattern pattern(String regex) {
        synchronized (sPatterns) {
            if (sPatterns.containsKey(regex)) return sPatterns.get(regex);
            Pattern pattern;
            try {
                pattern = Pattern.compile(regex);
            } catch (PatternSyntaxException e) {
                pattern = null;
            }
            sPatterns.put(regex, pattern);
            return pattern;
        }
    }
}
