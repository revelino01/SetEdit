package io.github.muntashirakon.setedit.autoset;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Decides what to write. {@link #evaluate} is idempotent: call it whenever anything may have changed.
 * <ul>
 * <li>A key's original value is saved when the first rule claims it and restored when the last one
 * lets go. While several rules claim it, the most recently activated one wins.</li>
 * <li>A value changed by someone else while claimed is left alone.</li>
 * <li>A rule's service commands run once when it becomes active, and again if they are edited meanwhile or
 * the phone restarts.</li>
 * <li>Setting triggers see the original value of claimed keys, so rules never chain or loop.</li>
 * </ul>
 */
public final class AutoEngine {
    /** Access to the settings tables. A null value means the key does not exist. */
    public interface Backend {
        @Nullable
        String read(@NonNull String table, @NonNull String name);

        boolean write(@NonNull String table, @NonNull String name, @Nullable String value);

        /** Run service commands in order, without waiting for them. */
        void run(@NonNull List<String> commands);

        /** Save {@link State} now; called before settings are written so a crash loses nothing. */
        void persist();
    }

    /** What we remember about a key we have taken over. */
    public static final class Hold {
        public String table;
        public String name;
        @Nullable
        public String original;
        @Nullable
        public String written;
        public boolean overridden;
    }

    public static final class State {
        /** Active rule ids, oldest activation first. */
        public final List<String> active = new ArrayList<>();
        public final Map<String, Hold> holds = new LinkedHashMap<>();
        /** Active rule id to the service commands already run for it. */
        public final Map<String, List<String>> commands = new HashMap<>();
        /** The boot {@link #commands} ran in. */
        public int boot = -1;

        /** Settings survive a restart but the effect of a service command may not, so let them run again. */
        public void setBoot(int current) {
            if (boot != current) commands.clear();
            boot = current;
        }
    }

    private final State mState;
    private final Backend mBackend;

    public AutoEngine(@NonNull State state, @NonNull Backend backend) {
        mState = state;
        mBackend = backend;
    }

    public void evaluate(@NonNull List<Rule> rules, @Nullable String foregroundPackage) {
        // Notice outside changes first, so triggers and restores both see them.
        for (Hold hold : mState.holds.values()) {
            if (!hold.overridden && !Objects.equals(mBackend.read(hold.table, hold.name), hold.written)) {
                hold.overridden = true;
            }
        }

        Map<String, Rule> matching = new LinkedHashMap<>();
        for (Rule rule : rules) {
            if (rule.enabled && matches(rule, foregroundPackage)) matching.put(rule.id, rule);
        }
        mState.active.retainAll(matching.keySet());
        for (String id : matching.keySet()) {
            if (!mState.active.contains(id)) mState.active.add(id);
        }

        Map<String, Rule.Change> wanted = new LinkedHashMap<>();
        for (String id : mState.active) {
            for (Rule.Change change : matching.get(id).changes) {
                if (!change.isCommand()) wanted.put(key(change.table, change.name), change);
            }
        }

        for (Map.Entry<String, Rule.Change> entry : wanted.entrySet()) {
            apply(entry.getKey(), entry.getValue());
        }
        for (String key : new ArrayList<>(mState.holds.keySet())) {
            if (!wanted.containsKey(key)) release(key);
        }

        List<String> commands = new ArrayList<>();
        mState.commands.keySet().retainAll(matching.keySet());
        for (String id : mState.active) {
            List<String> own = matching.get(id).commands();
            List<String> done = mState.commands.put(id, own);
            if (!own.equals(done)) commands.addAll(own);
        }
        mBackend.persist(); // before running, so that a crash cannot make a command run again and again
        if (!commands.isEmpty()) mBackend.run(commands);
    }

    private void apply(String key, Rule.Change change) {
        Hold hold = mState.holds.get(key);
        if (hold != null && hold.overridden) return;
        String current = mBackend.read(change.table, change.name);
        // Replace works on the value from before we took the key over, so it gives the same result every time.
        String value = ValueOps.resolve(change, hold != null ? hold.original : current);
        if (value == null) return; // replace found nothing to change: leave the key as it is
        boolean isNew = hold == null;
        if (isNew) {
            hold = new Hold();
            hold.table = change.table;
            hold.name = change.name;
            hold.original = current;
            mState.holds.put(key, hold);
        }
        hold.written = value;
        if (value.equals(current)) return;
        mBackend.persist();
        if (!mBackend.write(change.table, change.name, value)) {
            if (isNew) mState.holds.remove(key);
            else hold.written = current;
        }
    }

    private void release(String key) {
        Hold hold = mState.holds.get(key);
        if (!hold.overridden && !Objects.equals(hold.original, hold.written)
                && !mBackend.write(hold.table, hold.name, hold.original)) {
            return; // keep the hold and retry on the next evaluation
        }
        mState.holds.remove(key);
    }

    private boolean matches(Rule rule, @Nullable String foregroundPackage) {
        if (Rule.TRIGGER_APP.equals(rule.trigger)) {
            return rule.packageName.equals(foregroundPackage);
        }
        if (!Rule.TRIGGER_SETTING.equals(rule.trigger)) return false; // interval rules run on their own
        Hold hold = mState.holds.get(key(rule.table, rule.name));
        String value = hold != null && !hold.overridden ? hold.original : mBackend.read(rule.table, rule.name);
        return ValueOps.matches(rule.matchMode, rule.compare, rule.value, value);
    }

    private static String key(String table, String name) {
        return table + "/" + name;
    }
}
