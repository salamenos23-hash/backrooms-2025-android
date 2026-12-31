package com.moony6hp.filemanager;

import android.graphics.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Best-effort LED discovery and color-cycling via the existing root shell.
 * Not every device exposes a software-addressable LED here - a headset's
 * charge/status light, for instance, is very often a fixed-function
 * hardware indicator with no sysfs color control at all. This class only
 * ever reports what it actually finds on /sys/class/leds; it never
 * pretends an effect worked when nothing was there to drive.
 */
public final class LedController {

    private LedController() {}

    public static class LedNode {
        public final String name;
        LedNode(String name) { this.name = name; }
    }

    /** Blocking - call from a background thread. */
    public static List<LedNode> discover() {
        List<LedNode> nodes = new ArrayList<>();
        List<String> names = RootShell.exec("ls /sys/class/leds 2>/dev/null");
        for (String raw : names) {
            String name = raw.trim();
            if (name.isEmpty() || name.contains(" ")) continue;
            nodes.add(new LedNode(name));
        }
        return nodes;
    }

    private static boolean hasRedGreenBlueTriplet(List<LedNode> nodes) {
        boolean r = false, g = false, b = false;
        for (LedNode n : nodes) {
            String lower = n.name.toLowerCase(Locale.US);
            if (lower.contains("red")) r = true;
            if (lower.contains("green")) g = true;
            if (lower.contains("blue")) b = true;
        }
        return r && g && b;
    }

    private static LedNode findContaining(List<LedNode> nodes, String token) {
        for (LedNode n : nodes) {
            if (n.name.toLowerCase(Locale.US).contains(token)) return n;
        }
        return null;
    }

    /** Writes one step of a rainbow sweep. Blocking - call from a background thread. */
    public static void writeStep(List<LedNode> nodes, float hue) {
        int color = Color.HSVToColor(new float[]{hue, 1f, 1f});
        int r = Color.red(color), g = Color.green(color), b = Color.blue(color);

        if (hasRedGreenBlueTriplet(nodes)) {
            LedNode rn = findContaining(nodes, "red");
            LedNode gn = findContaining(nodes, "green");
            LedNode bn = findContaining(nodes, "blue");
            if (rn != null) writeBrightness(rn.name, r);
            if (gn != null) writeBrightness(gn.name, g);
            if (bn != null) writeBrightness(bn.name, b);
            return;
        }
        // No separate R/G/B channels found. Try a combined multi_intensity
        // node some kernels expose, and otherwise just pulse whatever
        // single-color LED exists so there's still a visible effect rather
        // than silently doing nothing.
        int brightest = Math.max(r, Math.max(g, b));
        for (LedNode n : nodes) {
            RootShell.exec("echo '" + r + " " + g + " " + b + "' > /sys/class/leds/" + n.name + "/multi_intensity 2>/dev/null");
            writeBrightness(n.name, brightest);
        }
    }

    private static void writeBrightness(String nodeName, int value) {
        RootShell.exec("echo " + value + " > /sys/class/leds/" + nodeName + "/brightness 2>/dev/null");
    }

    public static void turnOffAll(List<LedNode> nodes) {
        for (LedNode n : nodes) writeBrightness(n.name, 0);
    }
}
