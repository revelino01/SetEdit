package io.github.muntashirakon.setedit.autoset;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;

/**
 * Runs {@code /system/bin/service} with typed arguments, as the app itself (no root, no shell).
 * A command has no old value, so it is never undone.
 */
final class ServiceCommand {
    private static final String TAG = "AutoSet";
    private static final String BINARY = "/system/bin/service";
    private static final long TIMEOUT_MS = 5_000;
    private static final int MAX_OUTPUT = 2_000;
    /**
     * What "service call" prints when the call did not work, although it still exits with 0: a transport
     * error, or a reply that starts with an exception code (-1 to -9).
     */
    private static final Pattern ERROR_OUTPUT = Pattern.compile(
            "Parcel\\(\\s*(Error|(0x[0-9a-f]+:\\s*)?fffffff[7-9a-f]\\b)|does not exist");

    private static final ExecutorService sExecutor =
            Executors.newSingleThreadExecutor(r -> new Thread(r, "AutoSetCommand"));

    static final class Result {
        final int exitCode;
        final boolean timedOut;
        @NonNull
        final String output;

        Result(int exitCode, boolean timedOut, @NonNull String output) {
            this.exitCode = exitCode;
            this.timedOut = timedOut;
            this.output = output;
        }

        boolean isSuccess() {
            return !timedOut && exitCode == 0 && !ERROR_OUTPUT.matcher(output).find();
        }
    }

    private ServiceCommand() {
    }

    /**
     * Splits typed text into arguments at spaces and newlines. Text in single or double quotes stays
     * together, and a backslash keeps the next character as it is (except in single quotes). A leading
     * "service" is dropped, so a line copied from a terminal works too.
     *
     * @return the arguments, or null if a quote is not closed or the text ends with a backslash
     */
    @Nullable
    static List<String> split(@NonNull String text) {
        List<String> args = new ArrayList<>();
        StringBuilder arg = null; // null between arguments, so "" is an argument of its own
        char quote = 0;
        for (int i = 0; i < text.length(); ++i) {
            char c = text.charAt(i);
            if (quote == 0 && Character.isWhitespace(c)) {
                if (arg != null) args.add(arg.toString());
                arg = null;
                continue;
            }
            if (arg == null) arg = new StringBuilder();
            if (c == quote) {
                quote = 0;
            } else if (quote == 0 && (c == '"' || c == '\'')) {
                quote = c;
            } else if (c == '\\' && quote != '\'') {
                if (++i >= text.length()) return null;
                arg.append(text.charAt(i));
            } else {
                arg.append(c);
            }
        }
        if (quote != 0) return null;
        if (arg != null) args.add(arg.toString());
        if (!args.isEmpty() && (args.get(0).equals("service") || args.get(0).equals(BINARY))) args.remove(0);
        return args;
    }

    /** Runs commands in order on a background thread. */
    static void runAsync(@NonNull List<String> commands) {
        sExecutor.execute(() -> {
            for (String command : commands) run(command);
        });
    }

    /** Blocking: runs one command and logs how it went. */
    static void run(@NonNull String command) {
        List<String> args = split(command);
        if (args == null || args.isEmpty()) {
            Log.w(TAG, "Service command not valid: " + command);
            return;
        }
        args.add(0, BINARY);
        try {
            Result result = exec(args, TIMEOUT_MS);
            if (result.isSuccess()) {
                Log.i(TAG, "Service command ok: " + command + "\n" + result.output);
            } else {
                Log.w(TAG, "Service command failed (" + (result.timedOut ? "timed out" : "exit " + result.exitCode)
                        + "): " + command + "\n" + result.output);
            }
        } catch (IOException e) {
            Log.w(TAG, "Service command could not start: " + command, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Runs a program and collects the start of its output; it is killed after {@code timeoutMs}. */
    @NonNull
    static Result exec(@NonNull List<String> argv, long timeoutMs) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(argv).redirectErrorStream(true).start();
        AtomicBoolean timedOut = new AtomicBoolean();
        // Process.waitFor(timeout) needs Android 8. Killing the process also ends the read below.
        Timer timer = new Timer("AutoSetCommandTimeout", true);
        timer.schedule(new TimerTask() {
            @Override
            public void run() {
                timedOut.set(true);
                process.destroy();
            }
        }, timeoutMs);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            process.getOutputStream().close();
            InputStream in = process.getInputStream();
            byte[] buffer = new byte[1024];
            int count;
            while ((count = in.read(buffer)) != -1) {
                // Keep reading past the limit, or the program would block on a full pipe.
                output.write(buffer, 0, Math.min(count, MAX_OUTPUT - output.size()));
            }
        } catch (IOException e) {
            if (!timedOut.get()) throw e; // destroy() may close the stream while it is being read
        }
        try {
            int exitCode = process.waitFor();
            return new Result(exitCode, timedOut.get(), output.toString("UTF-8").trim());
        } finally {
            timer.cancel();
        }
    }
}
