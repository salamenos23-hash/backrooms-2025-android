package com.moony6hp.filemanager;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Activity;
import android.content.Intent;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * "Root Stuff" tab: a grab-bag of extras that only make sense once the
 * device is already rooted - a soundboard (plain local playback, nothing
 * more), a best-effort LED color cycler, device/root info, a few vibration
 * patterns, and quick reboot shortcuts.
 */
public class RootToolsActivity extends Activity {

    private static final int REQ_PICK_AUDIO = 501;

    private static final long[] PATTERN_HEARTBEAT = {0, 100, 100, 100, 100, 400};
    private static final long[] PATTERN_SOS = {0, 150, 100, 150, 100, 150, 300, 400, 100, 400, 100, 400, 300, 150, 100, 150, 100, 150};

    private Toolbar toolbar;
    private ProgressBar loading;
    private GridLayout soundGrid;
    private TextView textLedStatus;
    private TextView btnLedToggle;
    private TextView textDeviceInfo;
    private LinearLayout vibrateSection;

    private File soundDir;
    private MediaPlayer activePlayer;

    private List<LedController.LedNode> ledNodes;
    private volatile boolean ledCycling = false;

    private Vibrator vibrator;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_root_tools);

        toolbar = findViewById(R.id.toolbar);
        loading = findViewById(R.id.loading);
        soundGrid = findViewById(R.id.sound_grid);
        textLedStatus = findViewById(R.id.text_led_status);
        btnLedToggle = findViewById(R.id.btn_led_toggle);
        textDeviceInfo = findViewById(R.id.text_device_info);
        vibrateSection = findViewById(R.id.vibrate_section);

        toolbar.setTitle(R.string.root_stuff_title);
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationOnClickListener(v -> onBackPressed());

        soundDir = new File(getFilesDir(), "soundboard");
        soundDir.mkdirs();

        btnLedToggle.setOnClickListener(v -> toggleLed());
        findViewById(R.id.btn_vibe_buzz).setOnClickListener(v -> vibrateBuzz());
        findViewById(R.id.btn_vibe_heartbeat).setOnClickListener(v -> vibratePattern(PATTERN_HEARTBEAT));
        findViewById(R.id.btn_vibe_sos).setOnClickListener(v -> vibratePattern(PATTERN_SOS));
        findViewById(R.id.btn_reboot_normal).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_normal), ""));
        findViewById(R.id.btn_reboot_recovery).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_recovery), "recovery"));
        findViewById(R.id.btn_reboot_bootloader).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_bootloader), "bootloader"));

        setupVibrateSection();
        ensureRoot();
    }

    private void ensureRoot() {
        if (RootShell.isGranted()) {
            onRootReady();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.root_access_title)
                .setMessage(R.string.root_access_message)
                .setPositiveButton(R.string.grant, (d, w) -> requestRoot())
                .setNegativeButton(R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void requestRoot() {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            boolean ok = RootShell.requestRoot();
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (ok) {
                    onRootReady();
                } else {
                    Toast.makeText(this, R.string.root_access_denied, Toast.LENGTH_LONG).show();
                    finish();
                }
            });
        }).start();
    }

    private void onRootReady() {
        rebuildSoundboardTiles();
        loadDeviceInfo();
    }

    // ---------- soundboard ----------

    private void rebuildSoundboardTiles() {
        soundGrid.removeAllViews();
        List<File> clips = new ArrayList<>();
        File[] files = soundDir.listFiles();
        if (files != null) {
            for (File f : files) if (f.isFile()) clips.add(f);
        }
        Collections.sort(clips, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        for (File f : clips) soundGrid.addView(buildSoundTile(f));
        soundGrid.addView(buildAddTile());
    }

    private View buildSoundTile(final File file) {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundResource(R.drawable.bg_sound_tile);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = dp(96);
        lp.height = dp(96);
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        tile.setLayoutParams(lp);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setPadding(dp(8), dp(8), dp(8), dp(8));
        inner.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        icon.setImageResource(R.drawable.ic_audio);
        icon.setColorFilter(getColor(R.color.accent_teal));
        inner.addView(icon);

        TextView label = new TextView(this);
        label.setText(stripExtension(file.getName()));
        label.setTextColor(getColor(R.color.text_primary));
        label.setTextSize(11);
        label.setMaxLines(2);
        label.setGravity(Gravity.CENTER);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = dp(6);
        label.setLayoutParams(labelLp);
        inner.addView(label);

        tile.addView(inner);
        tile.setOnClickListener(v -> playClip(file));
        tile.setOnLongClickListener(v -> {
            showClipOptions(file);
            return true;
        });
        return tile;
    }

    private View buildAddTile() {
        FrameLayout tile = new FrameLayout(this);
        tile.setBackgroundResource(R.drawable.bg_sound_tile_add);
        GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
        lp.width = dp(96);
        lp.height = dp(96);
        lp.setMargins(dp(5), dp(5), dp(5), dp(5));
        tile.setLayoutParams(lp);

        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.VERTICAL);
        inner.setGravity(Gravity.CENTER);
        inner.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(28), dp(28)));
        icon.setImageResource(R.drawable.ic_add);
        icon.setColorFilter(getColor(R.color.accent_magenta));
        inner.addView(icon);

        TextView label = new TextView(this);
        label.setText(R.string.soundboard_add);
        label.setTextColor(getColor(R.color.accent_magenta));
        label.setTextSize(11);
        label.setTypeface(label.getTypeface(), android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = dp(6);
        label.setLayoutParams(labelLp);
        inner.addView(label);

        tile.addView(inner);
        tile.setOnClickListener(v -> pickAudio());
        return tile;
    }

    private String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void pickAudio() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        try {
            startActivityForResult(intent, REQ_PICK_AUDIO);
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importClip(data.getData());
        }
    }

    private void importClip(final Uri uri) {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String name = queryDisplayName(uri);
            if (name == null || name.trim().isEmpty()) {
                name = "clip_" + System.currentTimeMillis() + ".mp3";
            }
            final File dest = uniqueDest(name);
            final boolean ok = copyUriToFile(uri, dest);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (ok) {
                    rebuildSoundboardTiles();
                } else {
                    Toast.makeText(this, R.string.soundboard_import_failed, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private String queryDisplayName(Uri uri) {
        try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return cursor.getString(idx);
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private File uniqueDest(String name) {
        File dest = new File(soundDir, name);
        if (!dest.exists()) return dest;
        String base = stripExtension(name);
        String ext = name.length() > base.length() ? name.substring(base.length()) : "";
        int n = 1;
        File candidate;
        do {
            candidate = new File(soundDir, base + " (" + n + ")" + ext);
            n++;
        } while (candidate.exists());
        return candidate;
    }

    private boolean copyUriToFile(Uri uri, File dest) {
        try (InputStream in = getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(dest)) {
            if (in == null) return false;
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void playClip(File file) {
        stopPlayback();
        try {
            activePlayer = MediaPlayer.create(this, Uri.fromFile(file));
            if (activePlayer == null) {
                Toast.makeText(this, R.string.cannot_play_file, Toast.LENGTH_SHORT).show();
                return;
            }
            activePlayer.setOnCompletionListener(mp -> stopPlayback());
            activePlayer.start();
        } catch (Exception e) {
            Toast.makeText(this, R.string.cannot_play_file, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopPlayback() {
        if (activePlayer != null) {
            try {
                activePlayer.release();
            } catch (Exception ignored) {
            }
            activePlayer = null;
        }
    }

    private void showClipOptions(final File file) {
        String[] options = {getString(R.string.rename), getString(R.string.delete), getString(R.string.cancel)};
        new AlertDialog.Builder(this)
                .setTitle(stripExtension(file.getName()))
                .setItems(options, (d, which) -> {
                    if (which == 0) showRenameDialog(file);
                    else if (which == 1) deleteClip(file);
                })
                .show();
    }

    private void showRenameDialog(final File file) {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setText(stripExtension(file.getName()));
        input.setSelection(input.getText().length());
        new AlertDialog.Builder(this)
                .setTitle(R.string.rename)
                .setView(wrapInput(input))
                .setPositiveButton(R.string.ok, (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty()) return;
                    String ext = file.getName().substring(stripExtension(file.getName()).length());
                    File dest = uniqueDest(newName + ext);
                    if (!file.renameTo(dest)) {
                        Toast.makeText(this, R.string.rename_failed, Toast.LENGTH_SHORT).show();
                    }
                    rebuildSoundboardTiles();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void deleteClip(final File file) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete)
                .setMessage(getString(R.string.delete_confirm, 1))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    stopPlayback();
                    file.delete();
                    rebuildSoundboardTiles();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private FrameLayout wrapInput(EditText input) {
        FrameLayout wrapper = new FrameLayout(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = 48;
        lp.rightMargin = 48;
        input.setLayoutParams(lp);
        wrapper.addView(input);
        return wrapper;
    }

    // ---------- VR light (best-effort LED cycling) ----------

    private void toggleLed() {
        if (ledCycling) {
            ledCycling = false;
            return;
        }
        btnLedToggle.setEnabled(false);
        textLedStatus.setText(R.string.led_status_searching);
        new Thread(() -> {
            if (ledNodes == null) ledNodes = LedController.discover();
            final List<LedController.LedNode> nodes = ledNodes;
            runOnUiThread(() -> btnLedToggle.setEnabled(true));
            if (nodes.isEmpty()) {
                runOnUiThread(() -> textLedStatus.setText(R.string.led_status_none));
                return;
            }
            ledCycling = true;
            runOnUiThread(() -> {
                btnLedToggle.setText(R.string.led_stop);
                textLedStatus.setText(getString(R.string.led_status_cycling, nodes.size()));
            });
            float hue = 0f;
            while (ledCycling) {
                LedController.writeStep(nodes, hue);
                hue = (hue + 0.03f) % 1f;
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
            LedController.turnOffAll(nodes);
            runOnUiThread(() -> {
                btnLedToggle.setText(R.string.led_start);
                textLedStatus.setText(R.string.led_status_idle);
            });
        }).start();
    }

    // ---------- device & root info ----------

    private void loadDeviceInfo() {
        new Thread(() -> {
            List<String> uname = RootShell.exec("uname -a");
            String kernel = uname.isEmpty() ? "unknown" : uname.get(0);

            long totalSec = SystemClock.elapsedRealtime() / 1000;
            long h = totalSec / 3600;
            long m = (totalSec % 3600) / 60;

            ActivityManager am = (ActivityManager) getSystemService(ACTIVITY_SERVICE);
            String memStr = "unknown";
            if (am != null) {
                ActivityManager.MemoryInfo mem = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mem);
                memStr = FileOps.humanSize(mem.totalMem - mem.availMem) + " / " + FileOps.humanSize(mem.totalMem);
            }

            final String info = "Root: granted\n"
                    + "Kernel: " + kernel + "\n"
                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                    + "Uptime: " + h + "h " + m + "m\n"
                    + "Memory used: " + memStr;

            runOnUiThread(() -> textDeviceInfo.setText(info));
        }).start();
    }

    // ---------- vibration ----------

    private void setupVibrateSection() {
        vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
        boolean has = vibrator != null && vibrator.hasVibrator();
        vibrateSection.setVisibility(has ? View.VISIBLE : View.GONE);
    }

    private void vibrateBuzz() {
        if (vibrator == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createOneShot(200, VibrationEffect.DEFAULT_AMPLITUDE));
        } else {
            vibrator.vibrate(200);
        }
    }

    private void vibratePattern(long[] pattern) {
        if (vibrator == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
        } else {
            vibrator.vibrate(pattern, -1);
        }
    }

    // ---------- reboot ----------

    private void confirmReboot(final String label, final String target) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.reboot_title)
                .setMessage(getString(R.string.reboot_confirm, label))
                .setPositiveButton(R.string.ok, (d, w) -> doReboot(target))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void doReboot(final String target) {
        Toast.makeText(this, R.string.rebooting, Toast.LENGTH_SHORT).show();
        new Thread(() -> RootShell.exec(target.isEmpty() ? "reboot" : "reboot " + target)).start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ledCycling = false;
        stopPlayback();
    }
}
