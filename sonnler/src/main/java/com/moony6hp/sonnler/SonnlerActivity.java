package com.moony6hp.sonnler;

import android.app.ActivityManager;
import android.app.AlertDialog;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.MediaPlayer;
import android.media.projection.MediaProjectionManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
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

import androidx.core.content.FileProvider;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * Sonnler: no-root Quest tricks. Screenshot and recording go through
 * Android's own screen-capture permission (one system dialog, approved
 * per session) and a foreground service - never root, never a shell.
 */
public class SonnlerActivity extends Activity {

    private static final int REQ_PICK_AUDIO = 501;
    private static final int REQ_PICK_APK = 502;
    private static final int REQ_CAPTURE_SCREENSHOT = 601;
    private static final int REQ_CAPTURE_RECORD = 602;
    private static final int REQ_INSTALL_SOURCE = 701;
    private static final int REQ_NOTIF_PERMISSION = 801;

    private static final long[] PATTERN_HEARTBEAT = {0, 100, 100, 100, 100, 400};
    private static final long[] PATTERN_SOS = {0, 150, 100, 150, 100, 150, 300, 400, 100, 400, 100, 400, 300, 150, 100, 150, 100, 150};

    private Toolbar toolbar;
    private ProgressBar loading;
    private GridLayout soundGrid;
    private TextView textDeviceInfo;
    private LinearLayout vibrateSection;

    private File soundDir;
    private MediaPlayer activePlayer;

    private Vibrator vibrator;
    private CameraManager cameraManager;
    private String torchCameraId;
    private boolean torchOn = false;
    private boolean strobing = false;
    private boolean strobeOn = false;
    private final Handler strobeHandler = new Handler(Looper.getMainLooper());
    private final Runnable strobeRunnable = new Runnable() {
        @Override
        public void run() {
            if (!strobing) return;
            strobeOn = !strobeOn;
            try {
                cameraManager.setTorchMode(torchCameraId, strobeOn);
            } catch (Exception ignored) {
            }
            strobeHandler.postDelayed(this, 90);
        }
    };

    private Bitmap qrBitmap;

    private MediaProjectionManager projectionManager;
    private boolean isRecording = false;
    private File pendingInstallFile;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        toolbar = findViewById(R.id.toolbar);
        loading = findViewById(R.id.loading);
        soundGrid = findViewById(R.id.sound_grid);
        textDeviceInfo = findViewById(R.id.text_device_info);
        vibrateSection = findViewById(R.id.vibrate_section);

        toolbar.setTitle(R.string.app_name);

        soundDir = new File(getFilesDir(), "soundboard");
        soundDir.mkdirs();

        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);

        findViewById(R.id.btn_vibe_buzz).setOnClickListener(v -> vibrateBuzz());
        findViewById(R.id.btn_vibe_heartbeat).setOnClickListener(v -> vibratePattern(PATTERN_HEARTBEAT));
        findViewById(R.id.btn_vibe_sos).setOnClickListener(v -> vibratePattern(PATTERN_SOS));
        findViewById(R.id.btn_screenshot).setOnClickListener(v -> requestCapture(REQ_CAPTURE_SCREENSHOT));
        findViewById(R.id.btn_screenrecord).setOnClickListener(v -> toggleRecording());
        findViewById(R.id.btn_sideload).setOnClickListener(v -> pickApk());
        findViewById(R.id.btn_rgb_light).setOnClickListener(v ->
                startActivity(new Intent(this, RgbLightActivity.class)));
        findViewById(R.id.btn_qr_generate).setOnClickListener(v -> generateQrCode());
        findViewById(R.id.btn_qr_save).setOnClickListener(v -> saveQrCode());
        findViewById(R.id.btn_shortcut_display).setOnClickListener(v ->
                openSettingsShortcut(android.provider.Settings.ACTION_DISPLAY_SETTINGS));
        findViewById(R.id.btn_shortcut_cast).setOnClickListener(v ->
                openSettingsShortcut(android.provider.Settings.ACTION_CAST_SETTINGS));
        findViewById(R.id.btn_shortcut_accessibility).setOnClickListener(v ->
                openSettingsShortcut(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));

        setupVibrateSection();
        setupFlashlight();
        rebuildSoundboardTiles();
        loadDeviceInfo();
        requestNotificationPermissionIfNeeded();
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_PERMISSION);
            }
        }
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
            importApk(data.getData());
        } else if (requestCode == REQ_CAPTURE_SCREENSHOT && resultCode == RESULT_OK && data != null) {
            launchCapture(CaptureService.ACTION_SCREENSHOT, resultCode, data);
        } else if (requestCode == REQ_CAPTURE_RECORD && resultCode == RESULT_OK && data != null) {
            isRecording = true;
            ((TextView) findViewById(R.id.btn_screenrecord)).setText(R.string.screenrecord_stop);
            launchCapture(CaptureService.ACTION_START_RECORD, resultCode, data);
        }
    }

    private void importClip(final Uri uri) {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String name = queryDisplayName(uri);
            if (name == null || name.trim().isEmpty()) {
                name = "clip_" + System.currentTimeMillis() + ".mp3";
            }
            final File dest = uniqueDest(soundDir, name);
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

    private File uniqueDest(File dir, String name) {
        File dest = new File(dir, name);
        if (!dest.exists()) return dest;
        String base = stripExtension(name);
        String ext = name.length() > base.length() ? name.substring(base.length()) : "";
        int n = 1;
        File candidate;
        do {
            candidate = new File(dir, base + " (" + n + ")" + ext);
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
                    File dest = uniqueDest(soundDir, newName + ext);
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
                .setMessage(R.string.delete_confirm)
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
        findViewById(R.id.btn_flashlight_strobe).setOnClickListener(v -> toggleFlashlightStrobe());
    }

    private void toggleFlashlight() {
        if (cameraManager == null || torchCameraId == null) return;
        stopFlashlightStrobe();
        try {
            torchOn = !torchOn;
            cameraManager.setTorchMode(torchCameraId, torchOn);
            ((TextView) findViewById(R.id.btn_flashlight)).setText(torchOn ? R.string.flashlight_off : R.string.flashlight_on);
        } catch (Exception e) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleFlashlightStrobe() {
        if (cameraManager == null || torchCameraId == null) return;
        if (strobing) {
            stopFlashlightStrobe();
            return;
        }
        if (torchOn) {
            torchOn = false;
            ((TextView) findViewById(R.id.btn_flashlight)).setText(R.string.flashlight_on);
        }
        strobing = true;
        ((TextView) findViewById(R.id.btn_flashlight_strobe)).setText(R.string.flashlight_strobe_stop);
        strobeHandler.post(strobeRunnable);
    }

    private void stopFlashlightStrobe() {
        if (!strobing) return;
        strobing = false;
        strobeHandler.removeCallbacks(strobeRunnable);
        try {
            cameraManager.setTorchMode(torchCameraId, false);
        } catch (Exception ignored) {
        }
        ((TextView) findViewById(R.id.btn_flashlight_strobe)).setText(R.string.flashlight_strobe_start);
    }

    private void turnOffTorchIfNeeded() {
        stopFlashlightStrobe();
        if (cameraManager != null && torchCameraId != null && torchOn) {
            try {
                cameraManager.setTorchMode(torchCameraId, false);
            } catch (Exception ignored) {
            }
            torchOn = false;
        }
    }

    // ---------- device & network info ----------

    private void loadDeviceInfo() {
        new Thread(() -> {
            String kernel = System.getProperty("os.version");
            if (kernel == null) kernel = "unknown";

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
            final String info = "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                    + "Kernel: " + kernel + "\n"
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

    // ---------- screen capture (MediaProjection, no root) ----------

    private void requestCapture(int requestCode) {
        if (projectionManager == null) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivityForResult(projectionManager.createScreenCaptureIntent(), requestCode);
        } catch (Exception e) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleRecording() {
        if (isRecording) {
            isRecording = false;
            ((TextView) findViewById(R.id.btn_screenrecord)).setText(R.string.screenrecord_start);
            Intent stop = new Intent(this, CaptureService.class).setAction(CaptureService.ACTION_STOP_RECORD);
            startService(stop);
        } else {
            requestCapture(REQ_CAPTURE_RECORD);
        }
    }

    private void launchCapture(String action, int resultCode, Intent resultData) {
        Intent intent = new Intent(this, CaptureService.class);
        intent.setAction(action);
        intent.putExtra(CaptureService.EXTRA_RESULT_CODE, resultCode);
        intent.putExtra(CaptureService.EXTRA_RESULT_DATA, resultData);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    // ---------- sideload (standard installer, no root) ----------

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

    private void importApk(final Uri uri) {
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            File dest = new File(getCacheDir(), "sideload_" + System.currentTimeMillis() + ".apk");
            boolean ok = copyUriToFile(uri, dest);
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (ok) {
                    requestInstall(dest);
                } else {
                    Toast.makeText(this, R.string.sideload_import_failed, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void requestInstall(File apk) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstallFile = apk;
            Toast.makeText(this, R.string.allow_install_source, Toast.LENGTH_LONG).show();
            Intent settings = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            try {
                startActivityForResult(settings, REQ_INSTALL_SOURCE);
            } catch (Exception ignored) {
            }
            return;
        }
        launchInstaller(apk);
    }

    private void launchInstaller(File apk) {
        Uri apkUri = FileProvider.getUriForFile(this, "com.moony6hp.sonnler.fileprovider", apk);
        Intent install = new Intent(Intent.ACTION_VIEW);
        install.setDataAndType(apkUri, "application/vnd.android.package-archive");
        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(install);
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstallFile != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstallFile;
            pendingInstallFile = null;
            launchInstaller(f);
        }
    }

    // ---------- QR code generator (zxing, fully offline, no root) ----------

    private void generateQrCode() {
        EditText input = findViewById(R.id.edit_qr_text);
        String text = input.getText().toString().trim();
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.qr_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            BitMatrix matrix = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512);
            int w = matrix.getWidth();
            int h = matrix.getHeight();
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    bmp.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }
            qrBitmap = bmp;
            ImageView image = findViewById(R.id.image_qr_result);
            image.setImageBitmap(bmp);
            image.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveQrCode() {
        if (qrBitmap == null) {
            Toast.makeText(this, R.string.qr_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        final Bitmap bmp = qrBitmap;
        loading.setVisibility(View.VISIBLE);
        new Thread(() -> {
            String name = "qr_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
            boolean ok = false;
            try {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Sonnler");
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                        if (out != null) {
                            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                            ok = true;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            final boolean finalOk = ok;
            final String finalName = name;
            runOnUiThread(() -> {
                loading.setVisibility(View.GONE);
                if (finalOk) {
                    Toast.makeText(this, getString(R.string.qr_saved, finalName), Toast.LENGTH_SHORT).show();
                } else {
                    Toast.makeText(this, R.string.qr_save_failed, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    // ---------- quick settings shortcuts ----------

    private void openSettingsShortcut(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            Toast.makeText(this, R.string.no_app_found, Toast.LENGTH_SHORT).show();
        }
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
        strobeHandler.removeCallbacks(strobeRunnable);
        turnOffTorchIfNeeded();
        stopPlayback();
    }
}
