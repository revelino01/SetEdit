package io.github.muntashirakon.setedit.autoset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AutoEngineTest {
    private final Map<String, String> settings = new HashMap<>();
    private final List<String> writes = new ArrayList<>();
    private final List<String> commands = new ArrayList<>();
    private boolean failWrites;
    private final AutoEngine.State state = new AutoEngine.State();
    private final AutoEngine engine = new AutoEngine(state, new AutoEngine.Backend() {
        @Override
        public String read(String table, String name) {
            return settings.get(table + "/" + name);
        }

        @Override
        public boolean write(String table, String name, String value) {
            if (failWrites) return false;
            writes.add(name + "=" + value);
            if (value == null) settings.remove(table + "/" + name);
            else settings.put(table + "/" + name, value);
            return true;
        }

        @Override
        public void run(List<String> list) {
            commands.addAll(list);
        }

        @Override
        public void persist() {
        }
    });

    private static Rule appRule(String id, String pkg, String name, String value) {
        Rule rule = new Rule();
        rule.id = id;
        rule.packageName = pkg;
        rule.changes.add(new Rule.Change("system", name, value));
        return rule;
    }

    private static Rule settingRule(String id, String trigger, String triggerValue, String name, String value) {
        Rule rule = appRule(id, "", name, value);
        rule.trigger = Rule.TRIGGER_SETTING;
        rule.table = "system";
        rule.name = trigger;
        rule.value = triggerValue;
        return rule;
    }

    @Test
    public void appliesWhileAppIsOpenThenRestores() {
        settings.put("system/b", "10");
        List<Rule> rules = Collections.singletonList(appRule("1", "game", "b", "99"));
        engine.evaluate(rules, "game");
        assertEquals("99", settings.get("system/b"));
        engine.evaluate(rules, "game");
        engine.evaluate(rules, "home");
        assertEquals("10", settings.get("system/b"));
        assertEquals(Arrays.asList("b=99", "b=10"), writes);
    }

    @Test
    public void absentKeyIsDeletedAgain() {
        List<Rule> rules = Collections.singletonList(appRule("1", "game", "b", "99"));
        engine.evaluate(rules, "game");
        engine.evaluate(rules, "home");
        assertFalse(settings.containsKey("system/b"));
    }

    @Test
    public void manualChangeIsKept() {
        settings.put("system/b", "10");
        List<Rule> rules = Collections.singletonList(appRule("1", "game", "b", "99"));
        engine.evaluate(rules, "game");
        settings.put("system/b", "55");
        engine.evaluate(rules, "game");
        engine.evaluate(rules, "home");
        assertEquals("55", settings.get("system/b"));
        assertTrue(state.holds.isEmpty());
    }

    @Test
    public void switchingBetweenAppsKeepsTheFirstOriginal() {
        settings.put("system/b", "10");
        List<Rule> rules = Arrays.asList(appRule("1", "a", "b", "1"), appRule("2", "c", "b", "2"));
        engine.evaluate(rules, "a");
        engine.evaluate(rules, "c");
        assertEquals("2", settings.get("system/b"));
        engine.evaluate(rules, "home");
        assertEquals("10", settings.get("system/b"));
        assertEquals(Arrays.asList("b=1", "b=2", "b=10"), writes);
    }

    @Test
    public void newestRuleWinsAndEarlierOneReturns() {
        settings.put("system/b", "10");
        List<Rule> rules = Arrays.asList(settingRule("1", "t", "on", "b", "1"), appRule("2", "game", "b", "2"));
        settings.put("system/t", "on");
        engine.evaluate(rules, "home");
        engine.evaluate(rules, "game");
        assertEquals("2", settings.get("system/b"));
        engine.evaluate(rules, "home");
        assertEquals("1", settings.get("system/b"));
        settings.put("system/t", "off");
        engine.evaluate(rules, "home");
        assertEquals("10", settings.get("system/b"));
    }

    @Test
    public void rulesDoNotChainOrLoop() {
        settings.put("system/x", "1");
        settings.put("system/y", "0");
        List<Rule> rules = Arrays.asList(settingRule("1", "x", "1", "y", "1"), settingRule("2", "y", "1", "x", "0"));
        for (int i = 0; i < 5; ++i) engine.evaluate(rules, null);
        assertEquals("1", settings.get("system/x"));
        assertEquals(Collections.singletonList("y=1"), writes);
    }

    @Test
    public void removedRuleRestores() {
        settings.put("system/b", "10");
        engine.evaluate(Collections.singletonList(appRule("1", "game", "b", "99")), "game");
        engine.evaluate(Collections.<Rule>emptyList(), "game");
        assertEquals("10", settings.get("system/b"));
    }

    @Test
    public void failedWriteLeavesNothingToRestore() {
        failWrites = true;
        engine.evaluate(Collections.singletonList(appRule("1", "game", "b", "99")), "game");
        assertNull(settings.get("system/b"));
        assertTrue(state.holds.isEmpty());
    }

    @Test
    public void storedStateAndRulesSurviveARoundTrip() throws Exception {
        engine.evaluate(Collections.singletonList(appRule("1", "game", "b", "a\tb\nc")), "game");
        AutoEngine.State copy = AutoStore.stateFromJson(AutoStore.stateToJson(state));
        assertNull(copy.holds.get("system/b").original);
        assertEquals("a\tb\nc", copy.holds.get("system/b").written);
        assertEquals(state.active, copy.active);
        List<Rule> rules = AutoStore.rulesFromJson(AutoStore.rulesToJson(
                Collections.singletonList(settingRule("7", "t", "v", "n", "w"))));
        assertEquals("t", rules.get(0).name);
        assertEquals("w", rules.get(0).changes.get(0).value);
    }

    @Test
    public void intervalRulesAreLeftToTheScheduler() {
        Rule rule = appRule("1", "", "b", "1");
        rule.trigger = Rule.TRIGGER_INTERVAL;
        engine.evaluate(Collections.singletonList(rule), "game");
        assertTrue(writes.isEmpty());
        assertTrue(state.active.isEmpty());
    }

    @Test
    public void intervalIsStoredAndOldRulesGetTheDefault() throws Exception {
        Rule rule = appRule("1", "", "b", "1");
        rule.trigger = Rule.TRIGGER_INTERVAL;
        rule.intervalMinutes = 3;
        List<Rule> rules = AutoStore.rulesFromJson(AutoStore.rulesToJson(Collections.singletonList(rule)));
        assertEquals(Rule.TRIGGER_INTERVAL, rules.get(0).trigger);
        assertEquals(3, rules.get(0).intervalMinutes);
        String old = "[{\"id\":\"1\",\"enabled\":true,\"trigger\":\"app\",\"package\":\"p\","
                + "\"table\":\"system\",\"name\":\"\",\"value\":\"\",\"changes\":[]}]";
        assertEquals(new Rule().intervalMinutes, AutoStore.rulesFromJson(old).get(0).intervalMinutes);
    }

    @Test
    public void regexConditionTriggers() {
        settings.put("system/mode", "game_high");
        Rule rule = settingRule("1", "mode", "^game_", "b", "1");
        rule.matchMode = Rule.MATCH_REGEX;
        List<Rule> rules = Collections.singletonList(rule);
        engine.evaluate(rules, null);
        assertEquals("1", settings.get("system/b"));
        settings.put("system/mode", "normal");
        engine.evaluate(rules, null);
        assertNull(settings.get("system/b"));
    }

    @Test
    public void numberConditionTriggers() {
        settings.put("system/level", "30");
        Rule rule = settingRule("1", "level", "50", "b", "1");
        rule.matchMode = Rule.MATCH_NUMBER;
        rule.compare = "<";
        List<Rule> rules = Collections.singletonList(rule);
        engine.evaluate(rules, null);
        assertEquals("1", settings.get("system/b"));
        settings.put("system/level", "80");
        engine.evaluate(rules, null);
        assertNull(settings.get("system/b"));
    }

    @Test
    public void replaceAppliesOnceAndRestores() {
        settings.put("global/game", "com.garena.game.mho_13098_60");
        Rule rule = appRule("1", "game", "x", "unused");
        rule.changes.clear();
        rule.changes.add(new Rule.Change("global", "game", "_120", Rule.VALUE_REPLACE, "_\\d+$"));
        List<Rule> rules = Collections.singletonList(rule);
        engine.evaluate(rules, "game");
        assertEquals("com.garena.game.mho_13098_120", settings.get("global/game"));
        engine.evaluate(rules, "game");
        engine.evaluate(rules, "home");
        assertEquals("com.garena.game.mho_13098_60", settings.get("global/game"));
        assertEquals(Arrays.asList("game=com.garena.game.mho_13098_120", "game=com.garena.game.mho_13098_60"), writes);
    }

    @Test
    public void replaceUsesTheOriginalValueSoItDoesNotGrow() {
        settings.put("system/b", "x");
        Rule rule = appRule("1", "game", "b", "unused");
        rule.changes.clear();
        rule.changes.add(new Rule.Change("system", "b", "$0!", Rule.VALUE_REPLACE, "^.*$"));
        List<Rule> rules = Collections.singletonList(rule);
        for (int i = 0; i < 3; ++i) engine.evaluate(rules, "game");
        assertEquals("x!", settings.get("system/b"));
        assertEquals(Collections.singletonList("b=x!"), writes);
    }

    @Test
    public void replaceWithoutMatchWritesNothing() {
        settings.put("system/b", "other");
        Rule rule = appRule("1", "game", "b", "unused");
        rule.changes.clear();
        rule.changes.add(new Rule.Change("system", "b", "_120", Rule.VALUE_REPLACE, "_\\d+$"));
        List<Rule> rules = Collections.singletonList(rule);
        engine.evaluate(rules, "game");
        engine.evaluate(rules, "home");
        assertEquals("other", settings.get("system/b"));
        assertTrue(writes.isEmpty());
        assertTrue(state.holds.isEmpty());
    }

    private static Rule withCommands(Rule rule, String... commands) {
        for (String command : commands) rule.changes.add(new Rule.Change(Rule.TABLE_SERVICE, "", command));
        return rule;
    }

    @Test
    public void commandRunsOnceEachTimeTheRuleStarts() {
        settings.put("system/b", "10");
        List<Rule> rules = Collections.singletonList(withCommands(appRule("1", "game", "b", "99"), "call x 1", "call y 2"));
        engine.evaluate(rules, "home");
        assertTrue(commands.isEmpty());
        for (int i = 0; i < 3; ++i) engine.evaluate(rules, "game");
        assertEquals(Arrays.asList("call x 1", "call y 2"), commands);
        engine.evaluate(rules, "home");
        assertEquals(2, commands.size());
        assertEquals("10", settings.get("system/b"));
        assertEquals(Arrays.asList("b=99", "b=10"), writes);
        assertTrue(state.holds.isEmpty());
        engine.evaluate(rules, "game");
        assertEquals(4, commands.size());
    }

    @Test
    public void commandRunsForASettingTrigger() {
        Rule rule = withCommands(settingRule("1", "t", "on", "b", "1"), "call x 1");
        List<Rule> rules = Collections.singletonList(rule);
        engine.evaluate(rules, null);
        assertTrue(commands.isEmpty());
        settings.put("system/t", "on");
        engine.evaluate(rules, null);
        engine.evaluate(rules, null);
        assertEquals(Collections.singletonList("call x 1"), commands);
    }

    @Test
    public void editedCommandRunsAgainButOtherEditsDoNot() {
        engine.evaluate(Collections.singletonList(withCommands(appRule("1", "game", "b", "1"), "call x 1")), "game");
        engine.evaluate(Collections.singletonList(withCommands(appRule("1", "game", "b", "2"), "call x 1")), "game");
        assertEquals(Collections.singletonList("call x 1"), commands);
        engine.evaluate(Collections.singletonList(withCommands(appRule("1", "game", "b", "2"), "call x 2")), "game");
        assertEquals(Arrays.asList("call x 1", "call x 2"), commands);
    }

    @Test
    public void commandRunsAgainAfterARestartOfThePhoneOnly() throws Exception {
        List<Rule> rules = Collections.singletonList(withCommands(appRule("1", "game", "b", "1"), "call x 1"));
        state.setBoot(7);
        engine.evaluate(rules, "game");
        AutoEngine.State copy = AutoStore.stateFromJson(AutoStore.stateToJson(state));
        assertEquals(Collections.singletonList("call x 1"), copy.commands.get("1"));
        copy.setBoot(7);
        assertEquals(1, copy.commands.size());
        copy.setBoot(8);
        assertTrue(copy.commands.isEmpty());
        assertEquals(Collections.singletonList("1"), copy.active);
    }

    @Test
    public void oldStateFileLoads() throws Exception {
        AutoEngine.State old = AutoStore.stateFromJson("{\"active\":[\"1\"],\"holds\":[]}");
        assertEquals(Collections.singletonList("1"), old.active);
        assertTrue(old.commands.isEmpty());
        old.setBoot(3);
        assertEquals(3, old.boot);
    }
}
