package io.github.muntashirakon.setedit.autoset;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * "While [trigger] holds, set [changes]". Previous values come back when it stops holding.
 * Interval rules are different: they set [changes] every few minutes and never change them back.
 * A change can also be a service command: it runs once each time the trigger starts to hold (or on every
 * interval) and has nothing to give back.
 */
public final class Rule {
    public static final String TRIGGER_APP = "app";
    public static final String TRIGGER_SETTING = "setting";
    public static final String TRIGGER_INTERVAL = "interval";

    /** Setting trigger: how the watched value is compared. */
    public static final String MATCH_EQUALS = "equals";
    public static final String MATCH_REGEX = "regex";
    public static final String MATCH_NUMBER = "number";

    /** Change: what value is set. */
    public static final String VALUE_FIXED = "fixed";
    public static final String VALUE_REPLACE = "replace";

    /**
     * In place of a settings table: the change runs /system/bin/service. {@link Change#value} holds the
     * arguments and the other fields are unused.
     */
    public static final String TABLE_SERVICE = "service";

    /**
     * One settings key and the value it should have. In replace mode, {@link #find} is a regex run on the
     * key's current value and {@link #value} is its replacement ($1 refers to a group); no match, no write.
     */
    public static final class Change {
        @NonNull
        public final String table;
        @NonNull
        public final String name;
        @NonNull
        public final String value;
        @NonNull
        public final String mode;
        @NonNull
        public final String find;

        public Change(@NonNull String table, @NonNull String name, @NonNull String value) {
            this(table, name, value, VALUE_FIXED, "");
        }

        public Change(@NonNull String table, @NonNull String name, @NonNull String value,
                      @NonNull String mode, @NonNull String find) {
            this.table = table;
            this.name = name;
            this.value = value;
            this.mode = mode;
            this.find = find;
        }

        /** Whether this runs a service command rather than setting a key. */
        public boolean isCommand() {
            return TABLE_SERVICE.equals(table);
        }
    }

    @NonNull
    public String id = "";
    public boolean enabled = true;
    @NonNull
    public String trigger = TRIGGER_APP;
    /** App trigger: package name. */
    @NonNull
    public String packageName = "";
    /** Setting trigger: holds while this key has this value. */
    @NonNull
    public String table = "system";
    @NonNull
    public String name = "";
    @NonNull
    public String value = "";
    /** Setting trigger: {@link #MATCH_EQUALS}, {@link #MATCH_REGEX} or {@link #MATCH_NUMBER}. */
    @NonNull
    public String matchMode = MATCH_EQUALS;
    /** Setting trigger, number mode: one of {@link ValueOps#COMPARES}. */
    @NonNull
    public String compare = "==";
    /** Interval trigger: minutes between runs. */
    public int intervalMinutes = 15;
    @NonNull
    public final List<Change> changes = new ArrayList<>();

    /** The service commands among {@link #changes}, in order. */
    @NonNull
    List<String> commands() {
        List<String> commands = new ArrayList<>();
        for (Change change : changes) {
            if (change.isCommand()) commands.add(change.value);
        }
        return commands;
    }
}
