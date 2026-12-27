package io.github.muntashirakon.setedit.autoset;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Rules and engine state as JSON files (values may contain tabs and newlines). */
public final class AutoStore {
    private static final String TAG = "AutoStore";
    private static final String RULES = "auto_rules.json";
    private static final String STATE = "auto_state.json";

    @NonNull
    public static synchronized List<Rule> loadRules(@NonNull Context context) {
        String json = read(context, RULES);
        try {
            return json == null ? new ArrayList<>() : rulesFromJson(json);
        } catch (JSONException e) {
            Log.e(TAG, "Bad rules file", e);
            return new ArrayList<>();
        }
    }

    public static synchronized void saveRules(@NonNull Context context, @NonNull List<Rule> rules) {
        try {
            write(context, RULES, rulesToJson(rules));
        } catch (JSONException e) {
            Log.e(TAG, "Could not save rules", e);
        }
    }

    @NonNull
    public static AutoEngine.State loadState(@NonNull Context context) {
        String json = read(context, STATE);
        try {
            return json == null ? new AutoEngine.State() : stateFromJson(json);
        } catch (JSONException e) {
            Log.e(TAG, "Bad state file", e);
            return new AutoEngine.State();
        }
    }

    public static void saveState(@NonNull Context context, @NonNull AutoEngine.State state) {
        try {
            write(context, STATE, stateToJson(state));
        } catch (JSONException e) {
            Log.e(TAG, "Could not save state", e);
        }
    }

    @NonNull
    static String rulesToJson(@NonNull List<Rule> rules) throws JSONException {
        JSONArray array = new JSONArray();
        for (Rule rule : rules) {
            JSONArray changes = new JSONArray();
            for (Rule.Change change : rule.changes) {
                changes.put(new JSONObject().put("table", change.table).put("name", change.name)
                        .put("value", change.value).put("mode", change.mode).put("find", change.find));
            }
            array.put(new JSONObject().put("id", rule.id).put("enabled", rule.enabled)
                    .put("trigger", rule.trigger).put("package", rule.packageName)
                    .put("table", rule.table).put("name", rule.name).put("value", rule.value)
                    .put("match", rule.matchMode).put("compare", rule.compare)
                    .put("interval", rule.intervalMinutes).put("changes", changes));
        }
        return array.toString();
    }

    @NonNull
    static List<Rule> rulesFromJson(@NonNull String json) throws JSONException {
        JSONArray array = new JSONArray(json);
        List<Rule> rules = new ArrayList<>(array.length());
        for (int i = 0; i < array.length(); ++i) {
            JSONObject object = array.getJSONObject(i);
            Rule rule = new Rule();
            rule.id = object.getString("id");
            rule.enabled = object.getBoolean("enabled");
            rule.trigger = object.getString("trigger");
            rule.packageName = object.getString("package");
            rule.table = object.getString("table");
            rule.name = object.getString("name");
            rule.value = object.getString("value");
            // Fields added later are optional, so older rule files load with the old behaviour.
            rule.matchMode = object.optString("match", rule.matchMode);
            rule.compare = object.optString("compare", rule.compare);
            rule.intervalMinutes = object.optInt("interval", rule.intervalMinutes);
            JSONArray changes = object.getJSONArray("changes");
            for (int j = 0; j < changes.length(); ++j) {
                JSONObject change = changes.getJSONObject(j);
                rule.changes.add(new Rule.Change(change.getString("table"), change.getString("name"),
                        change.getString("value"), change.optString("mode", Rule.VALUE_FIXED),
                        change.optString("find", "")));
            }
            rules.add(rule);
        }
        return rules;
    }

    @NonNull
    static String stateToJson(@NonNull AutoEngine.State state) throws JSONException {
        JSONArray holds = new JSONArray();
        for (AutoEngine.Hold hold : state.holds.values()) {
            // put() drops null values, which is how an absent key is recorded
            holds.put(new JSONObject().put("table", hold.table).put("name", hold.name)
                    .put("original", hold.original).put("written", hold.written)
                    .put("overridden", hold.overridden));
        }
        JSONObject commands = new JSONObject();
        for (Map.Entry<String, List<String>> entry : state.commands.entrySet()) {
            commands.put(entry.getKey(), new JSONArray(entry.getValue()));
        }
        return new JSONObject().put("active", new JSONArray(state.active)).put("holds", holds)
                .put("commands", commands).put("boot", state.boot).toString();
    }

    @NonNull
    static AutoEngine.State stateFromJson(@NonNull String json) throws JSONException {
        JSONObject object = new JSONObject(json);
        AutoEngine.State state = new AutoEngine.State();
        JSONArray active = object.getJSONArray("active");
        for (int i = 0; i < active.length(); ++i) state.active.add(active.getString(i));
        JSONArray holds = object.getJSONArray("holds");
        for (int i = 0; i < holds.length(); ++i) {
            JSONObject item = holds.getJSONObject(i);
            AutoEngine.Hold hold = new AutoEngine.Hold();
            hold.table = item.getString("table");
            hold.name = item.getString("name");
            hold.original = item.has("original") ? item.getString("original") : null;
            hold.written = item.has("written") ? item.getString("written") : null;
            hold.overridden = item.getBoolean("overridden");
            state.holds.put(hold.table + "/" + hold.name, hold);
        }
        state.boot = object.optInt("boot", state.boot);
        JSONObject commands = object.optJSONObject("commands"); // missing in older state files
        if (commands != null) {
            for (Iterator<String> ids = commands.keys(); ids.hasNext(); ) {
                String id = ids.next();
                JSONArray list = commands.getJSONArray(id);
                List<String> done = new ArrayList<>(list.length());
                for (int i = 0; i < list.length(); ++i) done.add(list.getString(i));
                state.commands.put(id, done);
            }
        }
        return state;
    }

    @Nullable
    private static String read(Context context, String file) {
        try {
            return new String(new AtomicFile(new File(context.getFilesDir(), file)).readFully(),
                    StandardCharsets.UTF_8);
        } catch (FileNotFoundException e) {
            return null;
        } catch (IOException e) {
            Log.e(TAG, "Could not read " + file, e);
            return null;
        }
    }

    private static void write(Context context, String file, String content) {
        AtomicFile target = new AtomicFile(new File(context.getFilesDir(), file));
        FileOutputStream stream = null;
        try {
            stream = target.startWrite();
            stream.write(content.getBytes(StandardCharsets.UTF_8));
            target.finishWrite(stream);
        } catch (IOException e) {
            if (stream != null) target.failWrite(stream);
            Log.e(TAG, "Could not write " + file, e);
        }
    }
}
