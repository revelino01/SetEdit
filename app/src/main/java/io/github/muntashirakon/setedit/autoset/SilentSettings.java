package io.github.muntashirakon.setedit.autoset;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.topjohnwu.superuser.Shell;

import io.github.muntashirakon.setedit.SettingsType;

/**
 * Reads and writes settings without ever showing UI, unlike SettingsUtils, which may open
 * permission screens or dialogs and so cannot be used from a service.
 */
final class SilentSettings {
    private static final String TAG = "AutoSet";

    @Nullable
    static String read(@NonNull Context context, @NonNull String table, @NonNull String name) {
        ContentResolver resolver = context.getContentResolver();
        try {
            switch (table) {
                case SettingsType.SECURE_SETTINGS:
                    return Settings.Secure.getString(resolver, name);
                case SettingsType.GLOBAL_SETTINGS:
                    return Settings.Global.getString(resolver, name);
                default:
                    return Settings.System.getString(resolver, name);
            }
        } catch (Throwable th) {
            Log.w(TAG, "Could not read " + table + "/" + name, th);
            return null;
        }
    }

    static boolean write(@NonNull Context context, @NonNull String table, @NonNull String name,
                         @Nullable String value) {
        Log.i(TAG, "Set " + table + "/" + name + " = " + value);
        if (canWrite(context, table)) {
            Uri uri = Uri.parse("content://settings/" + table);
            try {
                if (value == null) {
                    remove(context, table, uri, name);
                } else {
                    insert(context, uri, name, value);
                }
                return true;
            } catch (Throwable th) {
                Log.w(TAG, "Could not write " + table + "/" + name, th);
            }
        }
        if (Boolean.TRUE.equals(Shell.isAppGrantedRoot())) {
            String command = value == null ? "settings delete " + table + " " + quote(name)
                    : "settings put " + table + " " + quote(name) + " " + quote(value);
            return Shell.cmd(command).exec().isSuccess();
        }
        Log.w(TAG, "No permission to write " + table + "/" + name);
        return false;
    }

    private static void remove(Context context, String table, Uri uri, String name) {
        try {
            context.getContentResolver().delete(uri, "name = ?", new String[]{name});
        } catch (IllegalArgumentException e) {
            // Android refuses to delete its own System keys, even ones that did not exist before a
            // rule set them. Store the closest thing to "unset" instead.
            if (!SettingsType.SYSTEM_SETTINGS.equals(table)) throw e;
            insert(context, uri, name, Settings.System.FONT_SCALE.equals(name) ? "1.0" : null);
        }
    }

    private static void insert(Context context, Uri uri, String name, @Nullable String value) {
        ContentValues values = new ContentValues(2);
        values.put("name", name);
        values.put("value", value);
        context.getContentResolver().insert(uri, values);
    }

    private static boolean canWrite(Context context, String table) {
        if (SettingsType.SYSTEM_SETTINGS.equals(table)) {
            return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context);
        }
        return ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static String quote(String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }
}
