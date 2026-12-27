package io.github.muntashirakon.setedit.autoset;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.muntashirakon.setedit.EditorUtils;
import io.github.muntashirakon.setedit.R;

/** Creates or edits one rule. */
public final class RuleDialog {
    private static final String[] TABLES = {"system", "secure", "global"};
    /** Table spinner positions for a change, which can also be a service command. */
    private static final String[] CHANGE_TABLES = {"system", "secure", "global", Rule.TABLE_SERVICE};
    /** Trigger spinner positions. */
    private static final String[] TRIGGERS = {Rule.TRIGGER_APP, Rule.TRIGGER_SETTING, Rule.TRIGGER_INTERVAL};
    /** Condition match mode spinner positions. */
    private static final String[] MATCH_MODES = {Rule.MATCH_EQUALS, Rule.MATCH_REGEX, Rule.MATCH_NUMBER};
    /** Change value mode spinner positions. */
    private static final String[] VALUE_MODES = {Rule.VALUE_FIXED, Rule.VALUE_REPLACE};

    public static void show(@NonNull FragmentActivity activity, @Nullable Rule existing, @NonNull Runnable onSaved) {
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_auto_rule, null);
        Spinner trigger = view.findViewById(R.id.trigger);
        View appSection = view.findViewById(R.id.app_section);
        View settingSection = view.findViewById(R.id.setting_section);
        View intervalSection = view.findViewById(R.id.interval_section);
        EditText intervalMinutes = view.findViewById(R.id.interval_minutes);
        TextView setLabel = view.findViewById(R.id.set_label);
        EditText packageName = view.findViewById(R.id.package_name);
        View condition = view.findViewById(R.id.condition);
        ViewGroup changes = view.findViewById(R.id.changes);
        CheckBox enabled = view.findViewById(R.id.enabled);

        trigger.setAdapter(adapter(activity, new String[]{activity.getString(R.string.autoset_trigger_app),
                activity.getString(R.string.autoset_trigger_setting),
                activity.getString(R.string.autoset_trigger_interval)}));
        trigger.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                appSection.setVisibility(position == 0 ? View.VISIBLE : View.GONE);
                settingSection.setVisibility(position == 1 ? View.VISIBLE : View.GONE);
                intervalSection.setVisibility(position == 2 ? View.VISIBLE : View.GONE);
                setLabel.setText(position == 2 ? R.string.autoset_set_interval : R.string.autoset_set);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
        view.findViewById(R.id.choose_app).setOnClickListener(v -> chooseApp(activity, packageName));
        condition.findViewById(R.id.row_remove).setVisibility(View.GONE);
        bindCondition(activity, condition, existing);
        view.findViewById(R.id.add_change).setOnClickListener(v -> addRow(activity, changes, null));

        enabled.setChecked(existing == null || existing.enabled);
        if (existing != null) {
            trigger.setSelection(Math.max(0, Arrays.asList(TRIGGERS).indexOf(existing.trigger)));
            packageName.setText(existing.packageName);
            intervalMinutes.setText(String.valueOf(existing.intervalMinutes));
            for (Rule.Change change : existing.changes) addRow(activity, changes, change);
        } else {
            addRow(activity, changes, null);
            intervalMinutes.setText(String.valueOf(new Rule().intervalMinutes));
        }

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.autoset_rule)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.close, null);
        if (existing != null) {
            builder.setNeutralButton(R.string.delete, (dialog, which) -> {
                List<Rule> rules = AutoStore.loadRules(activity);
                rules.removeIf(rule -> rule.id.equals(existing.id));
                save(activity, rules, onSaved);
            });
        }
        AlertDialog dialog = builder.create();
        // Set here so that invalid input keeps the dialog open.
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            Rule rule = new Rule();
            rule.id = existing != null ? existing.id : UUID.randomUUID().toString();
            rule.enabled = enabled.isChecked();
            rule.trigger = TRIGGERS[trigger.getSelectedItemPosition()];
            rule.packageName = text(packageName).trim();
            try {
                rule.intervalMinutes = Integer.parseInt(text(intervalMinutes).trim());
            } catch (NumberFormatException e) {
                rule.intervalMinutes = 0;
            }
            readCondition(condition, rule);
            for (int i = 0; i < changes.getChildCount(); ++i) {
                Rule.Change change = readChange(changes.getChildAt(i));
                if (!(change.isCommand() ? change.value : change.name).isEmpty()) rule.changes.add(change);
            }
            String error = validate(activity, rule);
            if (error != null) {
                Toast.makeText(activity, error, Toast.LENGTH_LONG).show();
                return;
            }
            List<Rule> rules = AutoStore.loadRules(activity);
            int index = 0;
            while (index < rules.size() && !rules.get(index).id.equals(rule.id)) ++index;
            if (index < rules.size()) rules.set(index, rule);
            else rules.add(rule);
            // A saved interval rule applies now, then every interval after.
            IntervalScheduler.forget(activity, rule.id);
            save(activity, rules, onSaved);
            dialog.dismiss();
            // Ask for write access now, while there is a screen to ask from.
            for (Rule.Change change : rule.changes) {
                if (change.isCommand()) continue; // needs no settings access
                Boolean granted = EditorUtils.checkSettingsPermission(activity, change.table);
                if (granted == null) break;
                if (!granted) {
                    EditorUtils.displayGrantPermissionMessage(activity);
                    break;
                }
            }
        }));
        dialog.show();
    }

    @Nullable
    private static String validate(FragmentActivity activity, Rule rule) {
        if (Rule.TRIGGER_APP.equals(rule.trigger)) {
            if (rule.packageName.isEmpty()) return activity.getString(R.string.autoset_error_package);
        } else if (Rule.TRIGGER_INTERVAL.equals(rule.trigger)) {
            if (rule.intervalMinutes < 1) return activity.getString(R.string.autoset_error_interval);
        } else {
            if (rule.name.isEmpty()) return activity.getString(R.string.autoset_error_condition);
            if (Rule.MATCH_REGEX.equals(rule.matchMode)) {
                String problem = ValueOps.patternError(rule.value);
                if (problem != null) return activity.getString(R.string.autoset_error_regex, problem);
            } else if (Rule.MATCH_NUMBER.equals(rule.matchMode) && ValueOps.number(rule.value) == null) {
                return activity.getString(R.string.autoset_error_number);
            }
        }
        if (rule.changes.isEmpty()) return activity.getString(R.string.autoset_error_changes);
        for (Rule.Change change : rule.changes) {
            if (change.isCommand()) {
                List<String> args = ServiceCommand.split(change.value);
                if (args == null || args.isEmpty()) return activity.getString(R.string.autoset_error_command);
                continue;
            }
            if (Rule.TRIGGER_SETTING.equals(rule.trigger)
                    && change.table.equals(rule.table) && change.name.equals(rule.name)) {
                return activity.getString(R.string.autoset_error_same_key);
            }
            if (!Rule.VALUE_REPLACE.equals(change.mode)) continue;
            if (change.find.isEmpty()) return activity.getString(R.string.autoset_error_find, change.name);
            String problem = ValueOps.patternError(change.find);
            if (problem != null) return activity.getString(R.string.autoset_error_regex, problem);
            if (!ValueOps.replacementValid(change.find, change.value)) {
                return activity.getString(R.string.autoset_error_replacement, change.name);
            }
        }
        return null;
    }

    private static void save(FragmentActivity activity, List<Rule> rules, Runnable onSaved) {
        AutoStore.saveRules(activity, rules);
        AutoSetService.refresh();
        IntervalScheduler.update(activity);
        onSaved.run();
    }

    private static void addRow(FragmentActivity activity, ViewGroup parent, @Nullable Rule.Change change) {
        View row = LayoutInflater.from(activity).inflate(R.layout.row_auto_change, parent, false);
        bindChange(activity, row, change);
        row.findViewById(R.id.row_remove).setOnClickListener(v -> parent.removeView(row));
        parent.addView(row);
    }

    /** The "setting has a value" condition: key, match mode, comparison and expected value. */
    private static void bindCondition(FragmentActivity activity, View row, @Nullable Rule rule) {
        bindKey(activity, row, TABLES, TABLES, rule == null ? null : rule.table, rule == null ? null : rule.name,
                rule == null ? null : rule.value);
        Spinner mode = row.findViewById(R.id.row_mode);
        Spinner compare = row.findViewById(R.id.row_compare);
        EditText value = row.findViewById(R.id.row_value);
        mode.setAdapter(adapter(activity, new String[]{activity.getString(R.string.autoset_match_equals),
                activity.getString(R.string.autoset_match_regex),
                activity.getString(R.string.autoset_match_number)}));
        compare.setAdapter(adapter(activity, ValueOps.COMPARES));
        onSelected(mode, position -> {
            compare.setVisibility(position == 2 ? View.VISIBLE : View.GONE);
            value.setHint(position == 1 ? R.string.autoset_regex_hint
                    : position == 2 ? R.string.autoset_number_hint : R.string.value);
        });
        if (rule == null) return;
        mode.setSelection(Math.max(0, Arrays.asList(MATCH_MODES).indexOf(rule.matchMode)));
        compare.setSelection(Math.max(0, Arrays.asList(ValueOps.COMPARES).indexOf(rule.compare)));
    }

    private static void readCondition(View row, Rule rule) {
        rule.table = TABLES[row.<Spinner>findViewById(R.id.row_table).getSelectedItemPosition()];
        rule.name = text(row.findViewById(R.id.row_name)).trim();
        rule.value = text(row.findViewById(R.id.row_value));
        rule.matchMode = MATCH_MODES[row.<Spinner>findViewById(R.id.row_mode).getSelectedItemPosition()];
        rule.compare = ValueOps.COMPARES[row.<Spinner>findViewById(R.id.row_compare).getSelectedItemPosition()];
        if (Rule.MATCH_NUMBER.equals(rule.matchMode)) rule.value = rule.value.trim();
    }

    /** A key to set (fixed value, or find and replace on its current value) or a service command to run. */
    private static void bindChange(FragmentActivity activity, View row, @Nullable Rule.Change change) {
        String[] labels = CHANGE_TABLES.clone();
        labels[labels.length - 1] = activity.getString(R.string.autoset_service_command);
        bindKey(activity, row, CHANGE_TABLES, labels, change == null ? null : change.table, change == null ? null : change.name,
                change == null ? null : change.value);
        Spinner table = row.findViewById(R.id.row_table);
        View name = row.findViewById(R.id.row_name);
        Spinner mode = row.findViewById(R.id.row_mode);
        EditText find = row.findViewById(R.id.row_find);
        EditText value = row.findViewById(R.id.row_value);
        find.setSaveEnabled(false);
        mode.setAdapter(adapter(activity, new String[]{activity.getString(R.string.autoset_value_fixed),
                activity.getString(R.string.autoset_value_replace)}));
        OnPosition update = position -> {
            boolean command = Rule.TABLE_SERVICE.equals(CHANGE_TABLES[table.getSelectedItemPosition()]);
            boolean replace = !command && mode.getSelectedItemPosition() == 1;
            name.setVisibility(command ? View.GONE : View.VISIBLE);
            mode.setVisibility(command ? View.GONE : View.VISIBLE);
            find.setVisibility(replace ? View.VISIBLE : View.GONE);
            value.setHint(command ? R.string.autoset_command_hint
                    : replace ? R.string.autoset_replace_hint : R.string.value);
        };
        onSelected(table, update);
        onSelected(mode, update);
        if (change == null) return;
        mode.setSelection(Math.max(0, Arrays.asList(VALUE_MODES).indexOf(change.mode)));
        find.setText(change.find);
    }

    private static Rule.Change readChange(View row) {
        String table = CHANGE_TABLES[row.<Spinner>findViewById(R.id.row_table).getSelectedItemPosition()];
        if (Rule.TABLE_SERVICE.equals(table)) {
            return new Rule.Change(table, "", text(row.findViewById(R.id.row_value)).trim());
        }
        String mode = VALUE_MODES[row.<Spinner>findViewById(R.id.row_mode).getSelectedItemPosition()];
        return new Rule.Change(table, text(row.findViewById(R.id.row_name)).trim(),
                text(row.findViewById(R.id.row_value)), mode,
                Rule.VALUE_REPLACE.equals(mode) ? text(row.findViewById(R.id.row_find)) : "");
    }

    private static void bindKey(FragmentActivity activity, View row, String[] tables, String[] labels,
                                @Nullable String tableName, @Nullable String name, @Nullable String value) {
        Spinner table = row.findViewById(R.id.row_table);
        table.setAdapter(adapter(activity, labels));
        // Rows share view ids, so the framework must not restore one row's text into all of them.
        row.<EditText>findViewById(R.id.row_name).setSaveEnabled(false);
        row.<EditText>findViewById(R.id.row_value).setSaveEnabled(false);
        for (int i = 0; i < tables.length; ++i) {
            if (tables[i].equals(tableName)) table.setSelection(i);
        }
        if (name != null) row.<EditText>findViewById(R.id.row_name).setText(name);
        if (value != null) row.<EditText>findViewById(R.id.row_value).setText(value);
    }

    private interface OnPosition {
        void onPosition(int position);
    }

    private static void onSelected(Spinner spinner, OnPosition listener) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                listener.onPosition(position);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private static String text(EditText view) {
        return view.getText() == null ? "" : view.getText().toString();
    }

    private static ArrayAdapter<String> adapter(FragmentActivity activity, String[] items) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(activity, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private static void chooseApp(FragmentActivity activity, EditText target) {
        PackageManager pm = activity.getPackageManager();
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = new ArrayList<>(pm.queryIntentActivities(launcher, 0));
        Collections.sort(apps, new ResolveInfo.DisplayNameComparator(pm));
        String[] labels = new String[apps.size()];
        for (int i = 0; i < labels.length; ++i) {
            labels[i] = apps.get(i).loadLabel(pm) + "\n" + apps.get(i).activityInfo.packageName;
        }
        new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.autoset_choose_app)
                .setItems(labels, (dialog, which) -> target.setText(apps.get(which).activityInfo.packageName))
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
