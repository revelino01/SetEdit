package io.github.muntashirakon.setedit.autoset;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Collections;
import java.util.List;

public class AutoStoreTest {
    @Test
    public void oldRulesLoadWithDefaults() throws Exception {
        String old = "[{\"id\":\"1\",\"enabled\":true,\"trigger\":\"setting\",\"package\":\"\",\"table\":\"system\","
                + "\"name\":\"t\",\"value\":\"on\",\"changes\":[{\"table\":\"global\",\"name\":\"b\",\"value\":\"9\"}]}]";
        Rule rule = AutoStore.rulesFromJson(old).get(0);
        assertEquals(Rule.MATCH_EQUALS, rule.matchMode);
        assertEquals("==", rule.compare);
        assertEquals(15, rule.intervalMinutes);
        assertEquals(Rule.VALUE_FIXED, rule.changes.get(0).mode);
        assertEquals("", rule.changes.get(0).find);
        assertEquals("9", rule.changes.get(0).value);
    }

    @Test
    public void newFieldsRoundTrip() throws Exception {
        Rule rule = new Rule();
        rule.id = "1";
        rule.trigger = Rule.TRIGGER_SETTING;
        rule.name = "fps";
        rule.value = "60";
        rule.matchMode = Rule.MATCH_NUMBER;
        rule.compare = ">=";
        rule.changes.add(new Rule.Change("global", "game", "_120", Rule.VALUE_REPLACE, "_\\d+$"));
        List<Rule> loaded = AutoStore.rulesFromJson(AutoStore.rulesToJson(Collections.singletonList(rule)));
        Rule back = loaded.get(0);
        assertEquals(Rule.MATCH_NUMBER, back.matchMode);
        assertEquals(">=", back.compare);
        Rule.Change change = back.changes.get(0);
        assertEquals(Rule.VALUE_REPLACE, change.mode);
        assertEquals("_\\d+$", change.find);
        assertEquals("_120", change.value);
    }

    @Test
    public void serviceCommandRoundTrips() throws Exception {
        Rule rule = new Rule();
        rule.id = "1";
        rule.changes.add(new Rule.Change("system", "b", "1"));
        rule.changes.add(new Rule.Change(Rule.TABLE_SERVICE, "", "call x 1 s16 \"a b\""));
        Rule back = AutoStore.rulesFromJson(AutoStore.rulesToJson(Collections.singletonList(rule))).get(0);
        assertEquals(2, back.changes.size());
        assertEquals(Collections.singletonList("call x 1 s16 \"a b\""), back.commands());
    }
}
