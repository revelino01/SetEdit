package io.github.muntashirakon.setedit.autoset;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * "While [trigger] holds, set [changes]". Previous values come back when it stops holding.
 * Interval rules are different: they set [changes] every few minutes and never change them back.
 */
public final class Rule {
    public static final String TRIGGER_APP = "app";
    public static final String TRIGGER_SETTING = "setting";
    public static final String TRIGGER_INTERVAL = "interval";

    /** One settings key and the value it should have. */
    public static final class Change {
        @NonNull
        public final String table;
        @NonNull
        public final String name;
        @NonNull
        public final String value;

        public Change(@NonNull String table, @NonNull String name, @NonNull String value) {
            this.table = table;
            this.name = name;
            this.value = value;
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
    /** Interval trigger: minutes between runs. */
    public int intervalMinutes = 15;
    @NonNull
    public final List<Change> changes = new ArrayList<>();
}
