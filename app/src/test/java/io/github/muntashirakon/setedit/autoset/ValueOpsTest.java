package io.github.muntashirakon.setedit.autoset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ValueOpsTest {
    private static Rule.Change replace(String find, String with) {
        return new Rule.Change("system", "k", with, Rule.VALUE_REPLACE, find);
    }

    @Test
    public void equalsIsExact() {
        assertTrue(ValueOps.matches(Rule.MATCH_EQUALS, "==", "on", "on"));
        assertFalse(ValueOps.matches(Rule.MATCH_EQUALS, "==", "on", "on "));
        assertFalse(ValueOps.matches(Rule.MATCH_EQUALS, "==", "", null));
    }

    @Test
    public void regexIsFoundAnywhereUnlessAnchored() {
        assertTrue(ValueOps.matches(Rule.MATCH_REGEX, "==", "_60$", "com.garena.game.mho_13098_60"));
        assertFalse(ValueOps.matches(Rule.MATCH_REGEX, "==", "_60$", "com.garena.game.mho_13098_120"));
        assertTrue(ValueOps.matches(Rule.MATCH_REGEX, "==", "mho", "com.garena.game.mho_13098_60"));
        assertFalse(ValueOps.matches(Rule.MATCH_REGEX, "==", "^mho", "com.garena.game.mho_13098_60"));
        assertTrue(ValueOps.matches(Rule.MATCH_REGEX, "==", "^(60|90|120)$", "90"));
    }

    @Test
    public void badRegexOrMissingKeyMatchesNothing() {
        assertFalse(ValueOps.matches(Rule.MATCH_REGEX, "==", "([", "(["));
        assertFalse(ValueOps.matches(Rule.MATCH_REGEX, "==", ".*", null));
        assertNotNull(ValueOps.patternError("(["));
        assertNull(ValueOps.patternError("_\\d+$"));
    }

    @Test
    public void numberComparisons() {
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, ">", "60", "120"));
        assertFalse(ValueOps.matches(Rule.MATCH_NUMBER, ">", "60", "60"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, ">=", "60", "60"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, "<", "60", "-1"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, "<=", "0.5", "0.50"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, "==", "1", "1.0"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, "!=", "1", "2"));
        assertTrue(ValueOps.matches(Rule.MATCH_NUMBER, "==", "5", " 5 "));
    }

    @Test
    public void nonNumbersNeverMatchANumberCondition() {
        assertFalse(ValueOps.matches(Rule.MATCH_NUMBER, "!=", "1", "abc"));
        assertFalse(ValueOps.matches(Rule.MATCH_NUMBER, "==", "1", null));
        assertFalse(ValueOps.matches(Rule.MATCH_NUMBER, "==", "x", "1"));
    }

    @Test
    public void fixedValueIgnoresTheCurrentValue() {
        Rule.Change fixed = new Rule.Change("system", "k", "99");
        assertEquals("99", ValueOps.resolve(fixed, "10"));
        assertEquals("99", ValueOps.resolve(fixed, null));
    }

    @Test
    public void replaceChangesOnlyTheMatchedPart() {
        assertEquals("com.garena.game.mho_13098_120",
                ValueOps.resolve(replace("_\\d+$", "_120"), "com.garena.game.mho_13098_60"));
        assertEquals("com.garena.game.mho_13098_120",
                ValueOps.resolve(replace("_\\d+$", "_120"), "com.garena.game.mho_13098_120"));
        assertEquals("b-a", ValueOps.resolve(replace("(\\w)-(\\w)", "$2-$1"), "a-b"));
        assertEquals("x,x", ValueOps.resolve(replace("\\d", "x"), "1,2"));
        assertEquals("$5", ValueOps.resolve(replace("\\d", "\\$5"), "1"));
    }

    @Test
    public void replaceWithoutAMatchSkips() {
        assertNull(ValueOps.resolve(replace("_\\d+$", "_120"), "com.other.app"));
        assertNull(ValueOps.resolve(replace("_\\d+$", "_120"), null));
        assertNull(ValueOps.resolve(replace("([", "x"), "(["));
        assertNull(ValueOps.resolve(replace("\\d", "$3"), "1"));
    }

    @Test
    public void nextWriteSkipsNoMatchAndSameValue() {
        assertEquals("a_120", ValueOps.nextWrite(replace("_\\d+$", "_120"), "a_60"));
        assertNull(ValueOps.nextWrite(replace("_\\d+$", "_120"), "a_120"));
        assertNull(ValueOps.nextWrite(replace("_\\d+$", "_120"), "a"));
        assertNull(ValueOps.nextWrite(new Rule.Change("system", "k", "1"), "1"));
        assertEquals("1", ValueOps.nextWrite(new Rule.Change("system", "k", "1"), null));
    }

    @Test
    public void replacementCheck() {
        assertTrue(ValueOps.replacementValid("_\\d+$", "_120"));
        assertTrue(ValueOps.replacementValid("(a)(b)", "$2$1$0"));
        assertTrue(ValueOps.replacementValid("(?<fps>\\d+)", "${fps}0"));
        assertTrue(ValueOps.replacementValid("x", "\\$\\\\"));
        assertFalse(ValueOps.replacementValid("(a)", "$2"));
        assertFalse(ValueOps.replacementValid("x", "cost$"));
        assertFalse(ValueOps.replacementValid("x", "a\\"));
        assertFalse(ValueOps.replacementValid("x", "${nope}"));
    }
}
