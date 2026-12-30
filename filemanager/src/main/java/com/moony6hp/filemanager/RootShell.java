package com.moony6hp.filemanager;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * Thin wrapper around a persistent "su" shell. Only works, and only ever
 * will, on a device that is already rooted (Magisk/SuperSU/KernelSU etc.
 * already installed by the device owner). This class does not attempt to
 * obtain root itself - it simply asks the device's existing root manager
 * for permission, exactly like any other root file manager does.
 */
public final class RootShell {

    private static Process rootProcess;
    private static DataOutputStream shellIn;
    private static BufferedReader shellOut;
    private static volatile boolean granted = false;

    private RootShell() {
    }

    public static synchronized boolean isGranted() {
        return granted;
    }

    /** Blocking - call from a background thread only. */
    public static synchronized boolean requestRoot() {
        if (granted && rootProcess != null) return true;
        try {
            rootProcess = Runtime.getRuntime().exec("su");
            shellIn = new DataOutputStream(rootProcess.getOutputStream());
            shellOut = new BufferedReader(new InputStreamReader(rootProcess.getInputStream()));
            String marker = "NEBULA_ROOT_OK_" + System.currentTimeMillis();
            shellIn.writeBytes("id\n");
            shellIn.writeBytes("echo " + marker + "\n");
            shellIn.flush();

            StringBuilder out = new StringBuilder();
            long deadline = System.currentTimeMillis() + 15000;
            while (System.currentTimeMillis() < deadline) {
                if (!shellOut.ready()) {
                    Thread.sleep(40);
                    continue;
                }
                String line = shellOut.readLine();
                if (line == null) break;
                out.append(line).append('\n');
                if (line.contains(marker)) break;
            }
            granted = out.toString().contains("uid=0");
            if (!granted) closeInternal();
            return granted;
        } catch (Exception e) {
            closeInternal();
            return false;
        }
    }

    /** Blocking - call from a background thread only. */
    public static synchronized List<String> exec(String command) {
        List<String> result = new ArrayList<>();
        if (!granted || shellIn == null || shellOut == null) return result;
        try {
            String marker = "NEBULA_END_" + System.nanoTime();
            shellIn.writeBytes(command + "\n");
            shellIn.writeBytes("echo " + marker + "\n");
            shellIn.flush();
            long deadline = System.currentTimeMillis() + 20000;
            while (System.currentTimeMillis() < deadline) {
                if (!shellOut.ready()) {
                    Thread.sleep(20);
                    continue;
                }
                String line = shellOut.readLine();
                if (line == null) break;
                if (line.contains(marker)) break;
                result.add(line);
            }
        } catch (Exception ignored) {
        }
        return result;
    }

    public static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    public static synchronized void close() {
        closeInternal();
    }

    private static void closeInternal() {
        try {
            if (shellIn != null) {
                shellIn.writeBytes("exit\n");
                shellIn.flush();
            }
        } catch (Exception ignored) {
        }
        try {
            if (rootProcess != null) rootProcess.destroy();
        } catch (Exception ignored) {
        }
        rootProcess = null;
        shellIn = null;
        shellOut = null;
        granted = false;
    }
}
