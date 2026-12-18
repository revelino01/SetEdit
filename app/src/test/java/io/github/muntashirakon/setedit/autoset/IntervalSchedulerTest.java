package io.github.muntashirakon.setedit.autoset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class IntervalSchedulerTest {
    private static final long MINUTE = 60_000;
    private final List<String> applied = new ArrayList<>();
    private final Map<String, Long> due = new HashMap<>();

    private static Rule interval(String id, int minutes) {
        Rule rule = new Rule();
        rule.id = id;
        rule.trigger = Rule.TRIGGER_INTERVAL;
        rule.intervalMinutes = minutes;
        rule.changes.add(new Rule.Change("system", "k", "v"));
        return rule;
    }

    private long run(List<Rule> rules, long now) {
        return IntervalScheduler.runDue(rules, due, now, rule -> applied.add(rule.id));
    }

    @Test
    public void newRuleRunsAtOnceThenEveryInterval() {
        List<Rule> rules = Collections.singletonList(interval("a", 5));
        assertEquals(1_000 + 5 * MINUTE, run(rules, 1_000));
        assertEquals(Collections.singletonList("a"), applied);
        // Too early: nothing happens, the alarm stays where it was.
        assertEquals(1_000 + 5 * MINUTE, run(rules, 2 * MINUTE));
        assertEquals(1, applied.size());
        // An alarm a little early still counts.
        run(rules, 1_000 + 5 * MINUTE - 2_000);
        assertEquals(2, applied.size());
    }

    @Test
    public void nextAlarmIsTheEarliestRule() {
        List<Rule> rules = Arrays.asList(interval("a", 10), interval("b", 3));
        assertEquals(3 * MINUTE, run(rules, 0));
        assertEquals(Arrays.asList("a", "b"), applied);
        assertEquals(6 * MINUTE, run(rules, 3 * MINUTE));
        assertEquals(Arrays.asList("a", "b", "b"), applied);
    }

    @Test
    public void otherRulesAndDisabledOnesAreIgnored() {
        Rule off = interval("off", 1);
        off.enabled = false;
        Rule app = interval("app", 1);
        app.trigger = Rule.TRIGGER_APP;
        due.put("gone", 5L);
        assertEquals(Long.MAX_VALUE, run(Arrays.asList(off, app), 0));
        assertEquals(0, applied.size());
        assertFalse(due.containsKey("gone"));
    }

    @Test
    public void shortenedIntervalRunsNow() {
        due.put("a", 60 * MINUTE);
        assertEquals(2 * MINUTE, run(Collections.singletonList(interval("a", 2)), 0));
        assertEquals(1, applied.size());
    }
}
