package io.github.muntashirakon.setedit.autoset;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs interval rules with AlarmManager, so they work without the accessibility service. One alarm
 * is kept for the rule that is due first; each run applies every rule that is due and sets the next.
 */
public final class IntervalScheduler {
    private static final String TAG = "AutoSet";
    static final String ACTION_RUN = "io.github.muntashirakon.setedit.autoset.RUN_INTERVAL";
    private static final String PREFS = "autoset_interval";
    private static final String KEY_BOOT = "boot";
    private static final String DUE_PREFIX = "due_";
    /** Alarms may fire a little early; a rule this close to due runs now rather than in a second alarm. */
    static final long SLACK_MS = 5_000;
    /** Wall-clock boot time differing by more than this means a reboot (or clock change) since the last run. */
    private static final long BOOT_TOLERANCE_MS = 60_000;

    private static final Object sLock = new Object();

    interface Applier {
        void apply(@NonNull Rule rule);
    }

    /** Applies due rules and reschedules, off the main thread. Call after rules change or the app starts. */
    public static void update(@NonNull Context context) {
        Context app = context.getApplicationContext();
        new Thread(() -> runNow(app), "AutoSetInterval").start();
    }

    /** Makes a rule due on the next run, so a saved or edited rule applies at once. */
    public static void forget(@NonNull Context context, @NonNull String ruleId) {
        synchronized (sLock) {
            prefs(context).edit().remove(DUE_PREFIX + ruleId).commit();
        }
    }

    /** Blocking: applies every due rule and schedules the next alarm. */
    static void runNow(@NonNull Context context) {
        List<String> commands = new ArrayList<>();
        synchronized (sLock) {
            SharedPreferences prefs = prefs(context);
            long now = SystemClock.elapsedRealtime();
            long boot = System.currentTimeMillis() - now;
            // Due times count from boot, so they are meaningless after a reboot: run everything then.
            boolean sameBoot = prefs.contains(KEY_BOOT) && Math.abs(prefs.getLong(KEY_BOOT, 0) - boot) < BOOT_TOLERANCE_MS;
            Map<String, Long> due = new HashMap<>();
            if (sameBoot) {
                for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                    if (entry.getKey().startsWith(DUE_PREFIX) && entry.getValue() instanceof Long) {
                        due.put(entry.getKey().substring(DUE_PREFIX.length()), (Long) entry.getValue());
                    }
                }
            }
            long next = runDue(AutoStore.loadRules(context), due, now, rule -> {
                apply(context, rule);
                commands.addAll(rule.commands());
            });
            SharedPreferences.Editor editor = prefs.edit().clear().putLong(KEY_BOOT, boot);
            for (Map.Entry<String, Long> entry : due.entrySet()) {
                editor.putLong(DUE_PREFIX + entry.getKey(), entry.getValue());
            }
            editor.commit();
            schedule(context, next);
        }
        // Outside the lock: a slow command must not block the screen that saves a rule.
        for (String command : commands) ServiceCommand.run(command);
    }

    /**
     * Applies the enabled interval rules whose time has come and updates {@code due} (rule id to
     * elapsed-realtime due time; missing means due now). Entries for other rules are dropped.
     *
     * @return when the next rule is due, or {@link Long#MAX_VALUE} if there are no interval rules
     */
    static long runDue(@NonNull List<Rule> rules, @NonNull Map<String, Long> due, long now, @NonNull Applier applier) {
        Map<String, Long> updated = new HashMap<>();
        long next = Long.MAX_VALUE;
        for (Rule rule : rules) {
            if (!rule.enabled || !Rule.TRIGGER_INTERVAL.equals(rule.trigger) || rule.intervalMinutes < 1) continue;
            long period = rule.intervalMinutes * 60_000L;
            Long when = due.get(rule.id);
            // A due time further away than one period means the interval was shortened.
            if (when == null || when > now + period || when <= now + SLACK_MS) {
                applier.apply(rule);
                when = now + period;
            }
            updated.put(rule.id, when);
            next = Math.min(next, when);
        }
        due.clear();
        due.putAll(updated);
        return next;
    }

    private static void apply(Context context, Rule rule) {
        for (Rule.Change change : rule.changes) {
            if (change.isCommand()) continue;
            String value = ValueOps.nextWrite(change, SilentSettings.read(context, change.table, change.name));
            if (value != null) SilentSettings.write(context, change.table, change.name, value);
        }
    }

    private static void schedule(Context context, long next) {
        AlarmManager alarms = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent intent = PendingIntent.getBroadcast(context, 0,
                new Intent(context, IntervalReceiver.class).setAction(ACTION_RUN), flags);
        if (next == Long.MAX_VALUE) {
            alarms.cancel(intent);
            return;
        }
        try {
            // Exact, and allowed in Doze, so short intervals keep their timing while the screen is off.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, intent);
            } else {
                alarms.setExact(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, intent);
            }
        } catch (SecurityException e) {
            // Exact alarms can be denied on some builds; an inexact one is better than none.
            Log.w(TAG, "Exact alarm refused, using an inexact one", e);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, intent);
            } else {
                alarms.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, next, intent);
            }
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
