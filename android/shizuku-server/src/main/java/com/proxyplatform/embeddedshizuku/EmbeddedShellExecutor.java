package com.proxyplatform.embeddedshizuku;

import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/** Short, bounded shell commands over Binder, never over the bootstrap ADB transport. */
public final class EmbeddedShellExecutor {
    private static final int MAX_OUTPUT_BYTES = 2 * 1024 * 1024;

    private EmbeddedShellExecutor() {}

    public static String execute(String command, long timeoutMs) throws Exception {
        if (timeoutMs <= 0) throw new IllegalArgumentException("timeoutMs must be positive");
        if (!Shizuku.pingBinder()) throw new IOException("The privileged service is not running");
        IRemoteProcess process = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                .newProcess(new String[]{"/system/bin/sh", "-c", "exec </dev/null 2>&1\n" + command}, null, null);
        ExecutorService reader = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "privileged-shell-reader");
            thread.setDaemon(true);
            return thread;
        });
        ParcelFileDescriptor input = null;
        Future<String> result = null;
        try {
            input = process.getInputStream();
            final ParcelFileDescriptor stdout = input;
            result = reader.submit(() -> {
                try (ParcelFileDescriptor.AutoCloseInputStream stream =
                             new ParcelFileDescriptor.AutoCloseInputStream(stdout)) {
                    ByteArrayOutputStream output = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    int count;
                    while ((count = stream.read(buffer)) != -1) {
                        if (output.size() + count > MAX_OUTPUT_BYTES) {
                            throw new IOException("Privileged command output exceeded 2 MiB");
                        }
                        output.write(buffer, 0, count);
                    }
                    int status = process.waitFor();
                    String text = output.toString(StandardCharsets.UTF_8.name());
                    if (status != 0) {
                        throw new IOException("Privileged command exited with code " + status + ": " + text);
                    }
                    return text;
                }
            });
            return result.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            throw new IOException("Privileged command timed out after " + timeoutMs + " ms", timeout);
        } catch (ExecutionException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof Exception) throw (Exception) cause;
            throw new IOException("Privileged command failed", cause);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        } finally {
            if (result != null) result.cancel(true);
            try { process.destroy(); } catch (Exception ignored) {}
            if (input != null) try { input.close(); } catch (IOException ignored) {}
            reader.shutdownNow();
        }
    }
}
