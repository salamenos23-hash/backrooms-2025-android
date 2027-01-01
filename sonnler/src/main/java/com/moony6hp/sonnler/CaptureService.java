package com.moony6hp.sonnler;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.WindowManager;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Drives screen capture using Android's own MediaProjection permission -
 * the same system dialog any screen recorder app uses. No root, no shell,
 * no vendor APIs. Must run as a foreground service while the projection
 * is active, which is a platform requirement, not a choice.
 */
public class CaptureService extends Service {

    public static final String ACTION_SCREENSHOT = "com.moony6hp.sonnler.action.SCREENSHOT";
    public static final String ACTION_START_RECORD = "com.moony6hp.sonnler.action.START_RECORD";
    public static final String ACTION_STOP_RECORD = "com.moony6hp.sonnler.action.STOP_RECORD";
    public static final String EXTRA_RESULT_CODE = "resultCode";
    public static final String EXTRA_RESULT_DATA = "resultData";

    private static final String CHANNEL_ID = "sonnler_capture";
    private static final int NOTIF_ID = 77;

    private MediaProjectionManager projectionManager;
    private MediaProjection projection;
    private VirtualDisplay virtualDisplay;
    private ImageReader imageReader;
    private MediaRecorder mediaRecorder;
    private Uri pendingVideoUri;
    private ParcelFileDescriptor pendingPfd;
    private boolean isRecording = false;

    @Override
    public void onCreate() {
        super.onCreate();
        projectionManager = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        createChannelIfNeeded();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP_RECORD.equals(action)) {
            stopRecording();
            return START_NOT_STICKY;
        }

        startForegroundCompat();

        int resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0);
        Intent resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA);
        if (resultData == null) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
            stopSelf();
            return START_NOT_STICKY;
        }

        projection = projectionManager.getMediaProjection(resultCode, resultData);
        if (projection == null) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        projection.registerCallback(new MediaProjection.Callback() {
            @Override
            public void onStop() {
                teardown();
            }
        }, null);

        if (ACTION_SCREENSHOT.equals(action)) {
            doScreenshot();
        } else if (ACTION_START_RECORD.equals(action)) {
            startRecording();
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startForegroundCompat() {
        Notification notif = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.capture_notification))
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .build();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }

    private void createChannelIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null && nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(ch);
            }
        }
    }

    private int[] displaySize() {
        WindowManager wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            android.graphics.Rect bounds = wm.getCurrentWindowMetrics().getBounds();
            return new int[]{bounds.width(), bounds.height(), (int) getResources().getDisplayMetrics().density};
        }
        DisplayMetrics metrics = new DisplayMetrics();
        if (wm != null) wm.getDefaultDisplay().getRealMetrics(metrics);
        return new int[]{metrics.widthPixels, metrics.heightPixels, Math.max(1, (int) metrics.density)};
    }

    // ---------- screenshot ----------

    private void doScreenshot() {
        int[] size = displaySize();
        final int width = size[0], height = size[1], density = Math.max(1, size[2]);
        imageReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2);
        virtualDisplay = projection.createVirtualDisplay("SonnlerScreenshot", width, height, density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.getSurface(), null, null);

        imageReader.setOnImageAvailableListener(reader -> {
            Image image = null;
            try {
                image = reader.acquireLatestImage();
                if (image != null) {
                    Bitmap bitmap = imageToBitmap(image, width, height);
                    saveScreenshot(bitmap);
                }
            } catch (Exception e) {
                Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
            } finally {
                if (image != null) image.close();
                teardown();
                stopSelf();
            }
        }, null);
    }

    private Bitmap imageToBitmap(Image image, int width, int height) {
        Image.Plane plane = image.getPlanes()[0];
        ByteBuffer buffer = plane.getBuffer();
        int pixelStride = plane.getPixelStride();
        int rowStride = plane.getRowStride();
        int rowPadding = rowStride - pixelStride * width;
        Bitmap raw = Bitmap.createBitmap(width + rowPadding / pixelStride, height, Bitmap.Config.ARGB_8888);
        raw.copyPixelsFromBuffer(buffer);
        return Bitmap.createBitmap(raw, 0, 0, width, height);
    }

    private void saveScreenshot(Bitmap bitmap) {
        try {
            String name = "Screenshot_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".png";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Sonnler");
            Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new RuntimeException("insert failed");
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            }
            Toast.makeText(this, getString(R.string.screenshot_saved, name), Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- recording ----------

    private void startRecording() {
        try {
            int[] size = displaySize();
            int width = size[0], height = size[1], density = Math.max(1, size[2]);

            String name = "Recording_" + new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date()) + ".mp4";
            ContentValues values = new ContentValues();
            values.put(MediaStore.Video.Media.DISPLAY_NAME, name);
            values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
            values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Sonnler");
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.put(MediaStore.Video.Media.IS_PENDING, 1);
            }
            pendingVideoUri = getContentResolver().insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values);
            if (pendingVideoUri == null) throw new RuntimeException("insert failed");
            pendingPfd = getContentResolver().openFileDescriptor(pendingVideoUri, "rw");

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);
            mediaRecorder.setVideoSize(width, height);
            mediaRecorder.setVideoFrameRate(30);
            mediaRecorder.setVideoEncodingBitRate(8_000_000);
            mediaRecorder.setOutputFile(pendingPfd.getFileDescriptor());
            mediaRecorder.prepare();

            virtualDisplay = projection.createVirtualDisplay("SonnlerRecording", width, height, density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, mediaRecorder.getSurface(), null, null);
            mediaRecorder.start();
            isRecording = true;
            Toast.makeText(this, R.string.screenrecord_start, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, R.string.capture_failed, Toast.LENGTH_SHORT).show();
            teardown();
            stopSelf();
        }
    }

    private void stopRecording() {
        if (!isRecording) {
            stopSelf();
            return;
        }
        try {
            mediaRecorder.stop();
        } catch (Exception ignored) {
        }
        try {
            mediaRecorder.release();
        } catch (Exception ignored) {
        }
        isRecording = false;
        try {
            if (pendingPfd != null) pendingPfd.close();
        } catch (Exception ignored) {
        }
        if (pendingVideoUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues done = new ContentValues();
            done.put(MediaStore.Video.Media.IS_PENDING, 0);
            getContentResolver().update(pendingVideoUri, done, null, null);
        }
        Toast.makeText(this, R.string.screenrecord_saved_gallery, Toast.LENGTH_LONG).show();
        teardown();
        stopSelf();
    }

    private void teardown() {
        if (virtualDisplay != null) {
            virtualDisplay.release();
            virtualDisplay = null;
        }
        if (imageReader != null) {
            imageReader.close();
            imageReader = null;
        }
        if (projection != null) {
            projection.stop();
            projection = null;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (isRecording) {
            try {
                mediaRecorder.stop();
                mediaRecorder.release();
            } catch (Exception ignored) {
            }
        }
        teardown();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
