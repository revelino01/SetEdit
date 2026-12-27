package io.github.muntashirakon.setedit.adapters;

import android.content.Intent;
import android.provider.Settings;
import android.view.View;
import android.widget.Filter;

import androidx.annotation.NonNull;
import androidx.core.util.Pair;
import androidx.fragment.app.FragmentActivity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.muntashirakon.setedit.R;
import io.github.muntashirakon.setedit.TableTypeInt;
import io.github.muntashirakon.setedit.autoset.AutoSetService;
import io.github.muntashirakon.setedit.autoset.AutoStore;
import io.github.muntashirakon.setedit.autoset.Rule;
import io.github.muntashirakon.setedit.autoset.RuleDialog;

public class AutoRulesRecyclerAdapter extends AbsRecyclerAdapter {
    /** A rule, or null for the "service is off" row. */
    private final List<Rule> rows = new ArrayList<>();
    private final List<Rule> matched = new ArrayList<>();
    private String query = "";

    AutoRulesRecyclerAdapter(FragmentActivity context) {
        super(context);
        refresh();
    }

    @Override
    public void refresh() {
        rows.clear();
        List<Rule> rules = AutoStore.loadRules(context);
        // Interval rules run without the accessibility service, so only nag when another kind needs it.
        boolean needsService = rules.isEmpty();
        for (Rule rule : rules) {
            if (!Rule.TRIGGER_INTERVAL.equals(rule.trigger)) needsService = true;
        }
        if (needsService && !AutoSetService.isEnabled(context)) rows.add(null);
        rows.addAll(rules);
        applyFilter();
    }

    public void createRule() {
        RuleDialog.show(context, null, this::refresh);
    }

    @Override
    public void filter(String constraint) {
        query = constraint == null ? "" : constraint;
        applyFilter();
    }

    @Override
    public void filter() {
        applyFilter();
    }

    private void applyFilter() {
        matched.clear();
        for (Rule rule : rows) {
            Pair<String, String> item = describe(rule);
            if (rule == null || (item.first + item.second).toLowerCase(Locale.ROOT).contains(query)) {
                matched.add(rule);
            }
        }
        notifyDataSetChanged();
    }

    private Pair<String, String> describe(Rule rule) {
        if (rule == null) {
            return new Pair<>(context.getString(R.string.autoset_off_title),
                    context.getString(R.string.autoset_off_summary));
        }
        String title;
        if (Rule.TRIGGER_APP.equals(rule.trigger)) {
            title = context.getString(R.string.autoset_title_app, rule.packageName);
        } else if (Rule.TRIGGER_INTERVAL.equals(rule.trigger)) {
            title = context.getString(R.string.autoset_title_interval, rule.intervalMinutes);
        } else if (Rule.MATCH_REGEX.equals(rule.matchMode)) {
            title = context.getString(R.string.autoset_title_setting_regex, rule.table, rule.name, rule.value);
        } else if (Rule.MATCH_NUMBER.equals(rule.matchMode)) {
            title = context.getString(R.string.autoset_title_setting_number, rule.table, rule.name, rule.compare,
                    rule.value);
        } else {
            title = context.getString(R.string.autoset_title_setting, rule.table, rule.name, rule.value);
        }
        StringBuilder summary = new StringBuilder();
        for (Rule.Change change : rule.changes) {
            if (summary.length() > 0) summary.append('\n');
            if (change.isCommand()) {
                summary.append("service ").append(change.value);
                continue;
            }
            summary.append(change.table).append('/').append(change.name);
            if (Rule.VALUE_REPLACE.equals(change.mode)) {
                summary.append(": ").append(change.find).append(" \u2192 ").append(change.value);
            } else summary.append(" = ").append(change.value);
        }
        if (!rule.enabled) summary.append('\n').append(context.getString(R.string.autoset_disabled));
        return new Pair<>(title, summary.toString());
    }

    @Override
    protected void onClickItem(View view, String keyName, String keyValue, int position) {
        Rule rule = matched.get(position);
        if (rule == null) {
            context.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } else RuleDialog.show(context, rule, this::refresh);
    }

    @NonNull
    @Override
    public List<Pair<String, String>> getAllItems() {
        List<Pair<String, String>> items = new ArrayList<>();
        for (Rule rule : rows) {
            if (rule != null) items.add(describe(rule));
        }
        return items;
    }

    @Override
    public int getListType() {
        return TableTypeInt.TABLE_AUTOSET;
    }

    @Override
    public boolean canCreate() {
        return true;
    }

    @Override
    public Pair<String, String> getItem(int position) {
        return describe(matched.get(position));
    }

    @Override
    public long getItemId(int position) {
        Rule rule = matched.get(position);
        return rule == null ? 0 : rule.id.hashCode();
    }

    @Override
    public int getItemCount() {
        return matched.size();
    }

    @Override
    protected Filter getFilter() {
        return null; // filtering is done in applyFilter()
    }
}
