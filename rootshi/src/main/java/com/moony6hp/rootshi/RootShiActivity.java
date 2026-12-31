package com.moony6hp.rootshi;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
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
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * RootShi - a standalone app that's nothing but root tricks: a soundboard,
 * a best-effort LED color cycler, device/root/battery/network info, a
 * flashlight strobe, a screenshot grabber, a cache cleaner, a process
 * manager, vibration patterns and quick reboot shortcuts. All gated behind
 * an su prompt on first launch, same as Nebula Files' Root Explorer.
 */
public class RootShiActivity extends Activity {

    private static final int REQ_PICK_AUDIO = 501;
    private static final int REQ_PICK_APK = 502;

    private static final long[] PATTERN_HEARTBEAT = {0, 100, 100, 100, 100, 400};
    private static final long[] PATTERN_SOS = {0, 150, 100, 150, 100, 150, 300, 400, 100, 400, 100, 400, 300, 150, 100, 150, 100, 150};

    private Toolbar toolbar;
    private ProgressBar loading;
    private GridLayout soundGrid;
    private TextView textLedStatus;
    private TextView btnLedToggle;
    private TextView textDeviceInfo;
    private LinearLayout vibrateSection;
    private LinearLayout processListContainer;

    private File soundDir;
    private MediaPlayer activePlayer;

    private List<LedController.LedNode> ledNodes;
    private volatile boolean ledCycling = false;

    private Vibrator vibrator;

    private CameraManager cameraManager;
    private String torchCameraId;
    private boolean torchOn = false;

    private String recordingPid;
    private File recordingDest;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        loading = findViewById(R.id.loading);
        soundGrid = findViewById(R.id.sound_grid);
        textLedStatus = findViewById(R.id.text_led_status);
        btnLedToggle = findViewById(R.id.btn_led_toggle);
        textDeviceInfo = findViewById(R.id.text_device_info);
        vibrateSection = findViewById(R.id.vibrate_section);
        processListContainer = findViewById(R.id.process_list_container);

        toolbar.setTitle(R.string.app_name);

        soundDir = new File(getFilesDir(), "soundboard");
        soundDir.mkdirs();

        btnLedToggle.setOnClickListener(v -> toggleLed());
        findViewById(R.id.btn_vibe_buzz).setOnClickListener(v -> vibrateBuzz());
        findViewById(R.id.btn_vibe_heartbeat).setOnClickListener(v -> vibratePattern(PATTERN_HEARTBEAT));
        findViewById(R.id.btn_vibe_sos).setOnClickListener(v -> vibratePattern(PATTERN_SOS));
        findViewById(R.id.btn_reboot_normal).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_normal), ""));
        findViewById(R.id.btn_reboot_recovery).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_recovery), "recovery"));
        findViewById(R.id.btn_reboot_bootloader).setOnClickListener(v -> confirmReboot(getString(R.string.reboot_bootloader), "bootloader"));
        findViewById(R.id.btn_screenshot).setOnClickListener(v -> takeScreenshot());
        findViewById(R.id.btn_screenrecord).setOnClickListener(v -> toggleRecording());
        findViewById(R.id.btn_sideload).setOnClickListener(v -> pickApk());
        findViewById(R.id.btn_clear_cache).setOnClickListener(v -> clearAppCaches());
        findViewById(R.id.btn_process_refresh).setOnClickListener(v -> refreshProcessList());

        setupVibrateSection();
        setupFlashlight();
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
        refreshProcessList();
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
        } else if (requestCode == REQ_PICK_APK && resultCode == RESULT_OK && data != null && data.getData() != null) {
            importAndInstallApk(data.getData());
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
                .setMessage(getString(R.string.delete_confirm))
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

    // ---------- LED cycling (best-effort) ----------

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

    // ---------- flashlight ----------

    private void setupFlashlight() {
        View section = findViewById(R.id.flashlight_section);
        cameraManager = (CameraManager) getSystemService(CAMERA_SERVICE);
        if (cameraManager == null || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            section.setVisibility(View.GONE);
            return;
        }
        try {
            for (String id : cameraManager.getCameraIdList()) {
                Boolean hasFlash = cameraManager.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                if (hasFlash != null && hasFlash) {
                    torchCameraId = id;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        if (torchCameraId == null) {
            section.setVisibility(View.GONE);
            return;
        }
        section.setVisibility(View.VISIBLE);
        findViewById(R.id.btn_flashlight).setOnClickListener(v -> toggleFlashlight());
    }

    private void toggleFlashlight() {
        if (cameraManager == null || torchCameraId == null) return;
        try {
            torchOn = !torchOn;
            cameraManager.setTorchMode(torchCameraId, torchOn);
            ((TextView) findViewById(R.id.btn_flashlight)).setText(torchOn ? R.string.flashlight_off : R.string.flashlight_on);
        } catch (Exception e) {
            Toast.makeText(this, R.string.root_op_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void turnOffTorchIfNeeded() {
        if (cameraManager != null && torchCameraId != null && torchOn) {
            try {
                cameraManager.setTorchMode(torchCameraId, false);
            } catch (Exception ignored) {
            }
            torchOn = false;
        }
    }

    // ---------- screenshot ----------

    private void takeScreenshot() {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            File picDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "RootShi");
            picDir.mkdirs();
            final String filename = "Screenshot_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".png";
            final File dest = new File(picDir, filename);
            RootShell.exec("screencap -p " + RootShell.quote(dest.getAbsolutePath()));
            RootShell.exec("chmod 666 " + RootShell.quote(dest.getAbsolutePath()));
            final boolean ok = dest.exists() && dest.length() > 0;
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                Toast.makeText(this, ok ? getString(R.string.screenshot_saved, dest.getAbsolutePath()) : getString(R.string.screenshot_failed), Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    // ---------- screen recording ----------

    private void toggleRecording() {
        if (recordingPid != null) {
            stopRecording();
        } else {
            startRecording();
        }
    }

    private void startRecording() {
        final TextView btn = findViewById(R.id.btn_screenrecord);
        btn.setEnabled(false);
        new Thread(() -> {
            File movieDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "RootShi");
            movieDir.mkdirs();
            final String filename = "Recording_" + new java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(new java.util.Date()) + ".mp4";
            final File dest = new File(movieDir, filename);
            List<String> out = RootShell.exec("screenrecord " + RootShell.quote(dest.getAbsolutePath()) + " & echo PID:$!");
            String pid = null;
            for (String line : out) {
                if (line.startsWith("PID:")) pid = line.substring(4).trim();
            }
            final String foundPid = pid;
            runOnUiThread(() -> {
                btn.setEnabled(true);
                if (foundPid == null || foundPid.isEmpty()) {
                    Toast.makeText(this, R.string.screenrecord_failed, Toast.LENGTH_SHORT).show();
                    return;
                }
                recordingPid = foundPid;
                recordingDest = dest;
                btn.setText(R.string.screenrecord_stop);
            });
        }).start();
    }

    private void stopRecording() {
        final TextView btn = findViewById(R.id.btn_screenrecord);
        final String pid = recordingPid;
        final File dest = recordingDest;
        recordingPid = null;
        recordingDest = null;
        btn.setEnabled(false);
        new Thread(() -> {
            RootShell.exec("kill -2 " + pid);
            try {
                Thread.sleep(700);
            } catch (InterruptedException ignored) {
            }
            final boolean ok = dest != null && dest.exists() && dest.length() > 0;
            runOnUiThread(() -> {
                btn.setEnabled(true);
                btn.setText(R.string.screenrecord_start);
                Toast.makeText(this, ok ? getString(R.string.screenrecord_saved, dest.getAbsolutePath()) : getString(R.string.screenrecord_failed), Toast.LENGTH_LONG).show();
            });
        }).start();
    }

    // ---------- sideload ----------

    private void pickApk() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/vnd.android.package-archive");
        try {
            startActivityForResult(intent, REQ_PICK_APK);
        } catch (Exception e) {
            intent.setType("*/*");
            try {
                startActivityForResult(intent, REQ_PICK_APK);
            } catch (Exception e2) {
                Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void importAndInstallApk(final Uri uri) {
        final TextView btn = findViewById(R.id.btn_sideload);
        btn.setEnabled(false);
        loading.setVisibility(View.VISIBLE);
        Toast.makeText(this, R.string.sideload_installing, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String name = queryDisplayName(uri);
            if (name == null || name.trim().isEmpty()) name = "sideload_" + System.currentTimeMillis() + ".apk";
            final String displayName = name;
            File tmp = new File(getCacheDir(), "sideload_" + System.currentTimeMillis() + ".apk");
            boolean copied = copyUriToFile(uri, tmp);
            if (!copied) {
                runOnUiThread(() -> {
                    loading.setVisibility(View.GONE);
                    btn.setEnabled(true);
                    Toast.makeText(this, getString(R.string.sideload_failed, "couldn't read file"), Toast.LENGTH_LONG).show();
                });
                return;
            }
            RootShell.exec("chmod 644 " + RootShell.quote(tmp.getAbsolutePath()));
            List<String> result = RootShell.exec("pm install -r " + RootShell.quote(tmp.getAbsolutePath()));
            tmp.delete();
            boolean success = false;
            String reason = "unknown error";
            for (String line : result) {
                if (line.contains("Success")) success = true;
                if (line.contains("Failure") || line.contains("Error")) reason = line.trim();
            }
            final boolean ok = success;
            final String reasonFinal = reason;
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                btn.setEnabled(true);
                if (ok) {
                    Toast.makeText(this, getString(R.string.sideload_success, displayName), Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, getString(R.string.sideload_failed, reasonFinal), Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    // ---------- deep clean ----------

    private void clearAppCaches() {
        final View btn = findViewById(R.id.btn_clear_cache);
        btn.setEnabled(false);
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            RootShell.exec("pm trim-caches 999999999999");
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                btn.setEnabled(true);
                Toast.makeText(this, R.string.clear_cache_done, Toast.LENGTH_SHORT).show();
            });
        }).start();
    }

    // ---------- process manager ----------

    private void refreshProcessList() {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            List<String> lines = RootShell.exec("ps -A -o PID,NAME 2>/dev/null");
            if (lines.isEmpty()) lines = RootShell.exec("ps 2>/dev/null");
            final List<String[]> rows = parseProcesses(lines);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                processListContainer.removeAllViews();
                if (rows.isEmpty()) {
                    TextView empty = new TextView(this);
                    empty.setText(R.string.process_none);
                    empty.setTextColor(getColor(R.color.text_secondary));
                    empty.setTextSize(12);
                    processListContainer.addView(empty);
                    return;
                }
                for (String[] row : rows) processListContainer.addView(buildProcessRow(row[0], row[1]));
            });
        }).start();
    }

    private List<String[]> parseProcesses(List<String> lines) {
        List<String[]> rows = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) continue;
            String upper = trimmed.toUpperCase(java.util.Locale.US);
            if (upper.startsWith("PID") || upper.startsWith("USER")) continue;
            String[] parts = trimmed.split("\\s+");
            if (parts.length < 2) continue;
            String pid = parts[0];
            if (!pid.matches("\\d+")) continue;
            String name = parts[parts.length - 1];
            rows.add(new String[]{pid, name});
            if (rows.size() >= 150) break;
        }
        return rows;
    }

    private View buildProcessRow(final String pid, final String name) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, dp(6));

        TextView pidView = new TextView(this);
        pidView.setText(pid);
        pidView.setTextColor(getColor(R.color.text_secondary));
        pidView.setTextSize(11);
        pidView.setLayoutParams(new LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(pidView);

        TextView nameView = new TextView(this);
        nameView.setText(name);
        nameView.setTextColor(getColor(R.color.text_primary));
        nameView.setTextSize(12);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(nameView);

        TextView kill = new TextView(this);
        kill.setText(R.string.process_kill);
        kill.setTextColor(getColor(R.color.danger));
        kill.setTextSize(11);
        kill.setPadding(dp(10), dp(4), dp(10), dp(4));
        kill.setBackgroundResource(R.drawable.bg_chip_unselected);
        kill.setOnClickListener(v -> confirmKill(pid, name));
        row.addView(kill);

        return row;
    }

    private void confirmKill(final String pid, String name) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.process_kill)
                .setMessage(getString(R.string.process_kill_confirm, name, pid))
                .setPositiveButton(R.string.ok, (d, w) -> new Thread(() -> {
                    RootShell.exec("kill -9 " + pid);
                    runOnUiThread(this::refreshProcessList);
                }).start())
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---------- device, root, battery & network info ----------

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
                memStr = humanSize(mem.totalMem - mem.availMem) + " / " + humanSize(mem.totalMem);
            }

            String battStr = "unknown";
            try {
                Intent batteryIntent = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (batteryIntent != null) {
                    int level = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                    int scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                    int status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                    int tempTenths = batteryIntent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1);
                    boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
                    if (level >= 0 && scale > 0) {
                        int pct = Math.round(level * 100f / scale);
                        battStr = pct + "%" + (charging ? " (charging)" : "");
                        if (tempTenths >= 0) battStr += ", " + (tempTenths / 10f) + "\u00B0C";
                    }
                }
            } catch (Exception ignored) {
            }

            String netStr;
            try {
                ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
                boolean online = false;
                if (cm != null) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(cm.getActiveNetwork());
                    online = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
                }
                netStr = (online ? "Online" : "Offline") + " \u00B7 " + localIpAddress();
            } catch (Exception e) {
                netStr = "unknown";
            }

            final String battFinal = battStr;
            final String netFinal = netStr;
            final String info = "Root: granted\n"
                    + "Kernel: " + kernel + "\n"
                    + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                    + "Uptime: " + h + "h " + m + "m\n"
                    + "Memory used: " + memStr + "\n"
                    + "Battery: " + battFinal + "\n"
                    + "Network: " + netFinal;

            runOnUiThread(() -> textDeviceInfo.setText(info));
        }).start();
    }

    private String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return new DecimalFormat("#.#").format(kb) + " KB";
        double mb = kb / 1024.0;
        if (mb < 1024) return new DecimalFormat("#.#").format(mb) + " MB";
        double gb = mb / 1024.0;
        return new DecimalFormat("#.#").format(gb) + " GB";
    }

    private String localIpAddress() {
        try {
            for (Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces(); ifaces.hasMoreElements(); ) {
                NetworkInterface iface = ifaces.nextElement();
                for (Enumeration<InetAddress> addrs = iface.getInetAddresses(); addrs.hasMoreElements(); ) {
                    InetAddress addr = addrs.nextElement();
                    if (!addr.isLoopbackAddress() && addr.getHostAddress() != null && addr.getHostAddress().indexOf(':') < 0) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "unknown";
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
    protected void onPause() {
        super.onPause();
        turnOffTorchIfNeeded();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        ledCycling = false;
        turnOffTorchIfNeeded();
        stopPlayback();
        if (recordingPid != null) {
            final String pid = recordingPid;
            new Thread(() -> RootShell.exec("kill -2 " + pid)).start();
        }
    }
}
