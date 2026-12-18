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
    /** Trigger spinner positions. */
    private static final String[] TRIGGERS = {Rule.TRIGGER_APP, Rule.TRIGGER_SETTING, Rule.TRIGGER_INTERVAL};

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
        bindRow(activity, condition, existing == null ? null
                : new Rule.Change(existing.table, existing.name, existing.value));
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
            Rule.Change when = readRow(condition);
            rule.table = when.table;
            rule.name = when.name;
            rule.value = when.value;
            for (int i = 0; i < changes.getChildCount(); ++i) {
                Rule.Change change = readRow(changes.getChildAt(i));
                if (!change.name.isEmpty()) rule.changes.add(change);
            }
            int error = validate(rule);
            if (error != 0) {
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

    private static int validate(Rule rule) {
        if (Rule.TRIGGER_APP.equals(rule.trigger)) {
            if (rule.packageName.isEmpty()) return R.string.autoset_error_package;
        } else if (Rule.TRIGGER_INTERVAL.equals(rule.trigger)) {
            if (rule.intervalMinutes < 1) return R.string.autoset_error_interval;
        } else if (rule.name.isEmpty()) {
            return R.string.autoset_error_condition;
        }
        if (rule.changes.isEmpty()) return R.string.autoset_error_changes;
        if (Rule.TRIGGER_SETTING.equals(rule.trigger)) {
            for (Rule.Change change : rule.changes) {
                if (change.table.equals(rule.table) && change.name.equals(rule.name)) {
                    return R.string.autoset_error_same_key;
                }
            }
        }
        return 0;
    }

    private static void save(FragmentActivity activity, List<Rule> rules, Runnable onSaved) {
        AutoStore.saveRules(activity, rules);
        AutoSetService.refresh();
        IntervalScheduler.update(activity);
        onSaved.run();
    }

    private static void addRow(FragmentActivity activity, ViewGroup parent, @Nullable Rule.Change change) {
        View row = LayoutInflater.from(activity).inflate(R.layout.row_auto_change, parent, false);
        bindRow(activity, row, change);
        row.findViewById(R.id.row_remove).setOnClickListener(v -> parent.removeView(row));
        parent.addView(row);
    }

    private static void bindRow(FragmentActivity activity, View row, @Nullable Rule.Change change) {
        Spinner table = row.findViewById(R.id.row_table);
        table.setAdapter(adapter(activity, TABLES));
        // Rows share view ids, so the framework must not restore one row's text into all of them.
        row.<EditText>findViewById(R.id.row_name).setSaveEnabled(false);
        row.<EditText>findViewById(R.id.row_value).setSaveEnabled(false);
        if (change == null) return;
        for (int i = 0; i < TABLES.length; ++i) {
            if (TABLES[i].equals(change.table)) table.setSelection(i);
        }
        row.<EditText>findViewById(R.id.row_name).setText(change.name);
        row.<EditText>findViewById(R.id.row_value).setText(change.value);
    }

    private static Rule.Change readRow(View row) {
        Spinner table = row.findViewById(R.id.row_table);
        return new Rule.Change(TABLES[table.getSelectedItemPosition()],
                text(row.findViewById(R.id.row_name)).trim(), text(row.findViewById(R.id.row_value)));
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
