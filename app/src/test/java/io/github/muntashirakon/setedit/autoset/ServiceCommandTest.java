package io.github.muntashirakon.setedit.autoset;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class ServiceCommandTest {
    @Test
    public void splitsAtSpaces() {
        assertEquals(Arrays.asList("call", "vivo_display_enhance", "6", "i32", "9", "i32", "1", "i32", "0", "i32", "1"),
                ServiceCommand.split("call vivo_display_enhance 6 i32 9 i32 1 i32 0 i32 1"));
        assertEquals(Arrays.asList("check", "power"), ServiceCommand.split("  check \n\t power "));
        assertTrue(ServiceCommand.split("  ").isEmpty());
    }

    @Test
    public void quotesKeepTextTogether() {
        assertEquals(Arrays.asList("call", "x", "1", "s16", "hello world", "s16", ""),
                ServiceCommand.split("call x 1 s16 \"hello world\" s16 ''"));
        assertEquals(Arrays.asList("a\"b", "c\\d", "e f"), ServiceCommand.split("'a\"b' 'c\\d' e\\ f"));
        assertNull(ServiceCommand.split("call \"x"));
        assertNull(ServiceCommand.split("call x\\"));
    }

    @Test
    public void shellSyntaxIsJustText() {
        assertEquals(Arrays.asList("list;", "reboot", "$(id)", "|", "cat"), ServiceCommand.split("list; reboot $(id) | cat"));
    }

    @Test
    public void leadingProgramNameIsDropped() {
        assertEquals(Collections.singletonList("list"), ServiceCommand.split("service list"));
        assertEquals(Collections.singletonList("list"), ServiceCommand.split("/system/bin/service list"));
        assertTrue(ServiceCommand.split("service").isEmpty());
    }

    private static boolean ok(int exitCode, String output) {
        return new ServiceCommand.Result(exitCode, false, output).isSuccess();
    }

    @Test
    public void errorsAreFoundInTheOutput() {
        assertTrue(ok(0, "Result: Parcel(00000000 00000001   '........')"));
        assertTrue(ok(0, "Result: Parcel(NULL)"));
        assertTrue(ok(0, "Service power: found"));
        // A later word may be negative; only the first one is the exception code.
        assertTrue(ok(0, "Result: Parcel(00000000 ffffffff   '........')"));
        assertFalse(ok(0, "Result: Parcel(Error: 0xffffffffffffffb6 \"Not a data message\")"));
        assertFalse(ok(0, "Result: Parcel(ffffffff 00000020 0065004e '.... ...N.e.')"));
        assertFalse(ok(0, "Result: Parcel(\n  0x00000000: ffffffff 0000004a 00650050 006d0072 '....J...P.e.r.m.')"));
        assertFalse(ok(0, "service: Service nope does not exist"));
        assertFalse(ok(10, ""));
        assertFalse(new ServiceCommand.Result(0, true, "").isSuccess());
    }

    @Test
    public void collectsOutputAndExitCode() throws Exception {
        ServiceCommand.Result result = ServiceCommand.exec(Arrays.asList("sh", "-c", "echo out; echo err >&2; exit 3"), 10_000);
        assertEquals("out\nerr", result.output);
        assertEquals(3, result.exitCode);
        assertFalse(result.timedOut);
    }

    @Test
    public void longOutputIsCutNotBlocked() throws Exception {
        ServiceCommand.Result result = ServiceCommand.exec(Arrays.asList("sh", "-c", "head -c 300000 /dev/zero | tr '\\0' x"), 10_000);
        assertEquals(2_000, result.output.length());
        assertTrue(result.isSuccess());
    }

    @Test
    public void slowProgramIsStopped() throws Exception {
        long start = System.nanoTime();
        ServiceCommand.Result result = ServiceCommand.exec(Arrays.asList("sleep", "30"), 300);
        assertTrue(result.timedOut);
        assertFalse(result.isSuccess());
        assertTrue(System.nanoTime() - start < 10_000_000_000L);
    }
}
