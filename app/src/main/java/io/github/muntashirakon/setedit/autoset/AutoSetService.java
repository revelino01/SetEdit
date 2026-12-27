package io.github.muntashirakon.setedit.autoset;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * Runs the rules. An accessibility service is told about app switches without polling, is restarted
 * by the system after a reboot, and can host the settings observers too.
 */
public class AutoSetService extends AccessibilityService {
    private static final long DEBOUNCE_MS = 300;
    private static final String SYSTEM_UI = "com.android.systemui";

    private static volatile AutoSetService sInstance;

    private HandlerThread mThread;
    private Handler mHandler;
    private AutoEngine mEngine;
    private ContentObserver mObserver;
    @Nullable
    private volatile String mForegroundPackage;

    private volatile boolean mPending;

    private final Runnable mEvaluate = () -> {
        mPending = false;
        mEngine.evaluate(AutoStore.loadRules(this), mForegroundPackage);
    };

    public static boolean isEnabled(@NonNull Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName self = new ComponentName(context, AutoSetService.class);
        for (String flat : TextUtils.split(enabled, ":")) {
            if (self.equals(ComponentName.unflattenFromString(flat))) return true;
        }
        return false;
    }

    /** Apply rule edits now. Does nothing while the service is off. */
    public static void refresh() {
        AutoSetService service = sInstance;
        if (service != null) service.schedule();
    }

    @Override
    protected void onServiceConnected() {
        mThread = new HandlerThread("AutoSet");
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        AutoEngine.State state = AutoStore.loadState(this);
        // Android 7+; before that the count is always 0 and commands are not repeated after a restart.
        state.setBoot(Settings.Global.getInt(getContentResolver(), "boot_count", 0));
        mEngine = new AutoEngine(state, new AutoEngine.Backend() {
            @Override
            public String read(@NonNull String table, @NonNull String name) {
                return SilentSettings.read(AutoSetService.this, table, name);
            }

            @Override
            public boolean write(@NonNull String table, @NonNull String name, @Nullable String value) {
                return SilentSettings.write(AutoSetService.this, table, name, value);
            }

            @Override
            public void run(@NonNull List<String> commands) {
                ServiceCommand.runAsync(commands);
            }

            @Override
            public void persist() {
                AutoStore.saveState(AutoSetService.this, state);
            }
        });
        mObserver = new ContentObserver(mHandler) {
            @Override
            public void onChange(boolean selfChange) {
                schedule();
            }
        };
        for (String table : new String[]{"system", "secure", "global"}) {
            getContentResolver().registerContentObserver(Uri.parse("content://settings/" + table), true, mObserver);
        }
        sInstance = this;
        schedule();
    }

    private void schedule() {
        // Not restarting an already pending run keeps constantly changing settings from starving it.
        if (!mPending) {
            mPending = true;
            mHandler.postDelayed(mEvaluate, DEBOUNCE_MS);
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (mHandler == null || event.getPackageName() == null || event.getClassName() == null) return;
        String packageName = event.getPackageName().toString();
        // Only real screens count: the keyboard, shade, dialogs and toasts are not activities.
        if (SYSTEM_UI.equals(packageName) || !isActivity(packageName, event.getClassName().toString())) return;
        if (packageName.equals(mForegroundPackage)) return;
        mForegroundPackage = packageName;
        mHandler.removeCallbacks(mEvaluate);
        mHandler.postDelayed(mEvaluate, DEBOUNCE_MS);
    }

    private boolean isActivity(String packageName, String className) {
        try {
            getPackageManager().getActivityInfo(new ComponentName(packageName, className), 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        // Turned off by the user: give every value back.
        sInstance = null;
        getContentResolver().unregisterContentObserver(mObserver);
        mHandler.removeCallbacks(mEvaluate);
        mHandler.post(() -> {
            List<Rule> none = Collections.emptyList();
            mEngine.evaluate(none, null);
        });
        mThread.quitSafely();
        return false;
    }
}
