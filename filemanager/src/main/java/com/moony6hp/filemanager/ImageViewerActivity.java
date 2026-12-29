package com.moony6hp.filemanager;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;

public class ImageViewerActivity extends Activity {

    private ImageView imageView;
    private ProgressBar loading;
    private TextView filenameText;
    private TextView counterText;
    private View topBar;

    private ArrayList<String> paths;
    private int index;

    private final Matrix matrix = new Matrix();
    private float scale = 1f;
    private boolean chromeVisible = true;
    private ScaleGestureDetector scaleDetector;
    private GestureDetector gestureDetector;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_image_viewer);

        imageView = findViewById(R.id.image_view);
        loading = findViewById(R.id.loading);
        filenameText = findViewById(R.id.filename);
        counterText = findViewById(R.id.counter);
        topBar = findViewById(R.id.top_bar);
        ImageButton back = findViewById(R.id.back_button);
        ImageButton share = findViewById(R.id.share_button);

        back.setOnClickListener(v -> finish());
        share.setOnClickListener(v -> shareCurrent());

        paths = getIntent().getStringArrayListExtra("paths");
        index = getIntent().getIntExtra("index", 0);
        if (paths == null) paths = new ArrayList<>();

        imageView.setScaleType(ImageView.ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(this, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float newScale = Math.max(1f, Math.min(scale * factor, 6f));
                float applied = newScale / scale;
                scale = newScale;
                matrix.postScale(applied, applied, detector.getFocusX(), detector.getFocusY());
                imageView.setImageMatrix(matrix);
                return true;
            }
        });

        gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (scale > 1.01f) {
                    scale = 1f;
                    resetFit();
                } else {
                    scale = 3f;
                    matrix.postScale(3f, 3f, e.getX(), e.getY());
                    imageView.setImageMatrix(matrix);
                }
                return true;
            }

            @Override
            public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                if (scale <= 1.05f && e1 != null) {
                    float dx = e2.getX() - e1.getX();
                    if (Math.abs(dx) > 120 && Math.abs(velocityX) > 400) {
                        if (dx < 0) showAt(index + 1);
                        else showAt(index - 1);
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                toggleChrome();
                return true;
            }
        });

        final float[] lastTouch = new float[2];
        imageView.setOnTouchListener((v, event) -> {
            scaleDetector.onTouchEvent(event);
            gestureDetector.onTouchEvent(event);
            if (event.getPointerCount() == 1 && scale > 1.01f) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        lastTouch[0] = event.getX();
                        lastTouch[1] = event.getY();
                        break;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getX() - lastTouch[0];
                        float dy = event.getY() - lastTouch[1];
                        matrix.postTranslate(dx, dy);
                        imageView.setImageMatrix(matrix);
                        lastTouch[0] = event.getX();
                        lastTouch[1] = event.getY();
                        break;
                }
            }
            return true;
        });

        showAt(index);
    }

    private void toggleChrome() {
        chromeVisible = !chromeVisible;
        topBar.animate().alpha(chromeVisible ? 1f : 0f).setDuration(200).start();
    }

    private Bitmap currentBitmap;

    private void resetFit() {
        if (currentBitmap != null) centerImage(currentBitmap);
        else {
            matrix.reset();
            imageView.setImageMatrix(matrix);
        }
    }

    private void showAt(int newIndex) {
        if (paths.isEmpty() || newIndex < 0 || newIndex >= paths.size()) return;
        index = newIndex;
        scale = 1f;
        matrix.reset();
        imageView.setImageMatrix(matrix);
        loading.setVisibility(View.VISIBLE);
        final String path = paths.get(index);
        final File file = new File(path);
        filenameText.setText(file.getName());
        counterText.setText((index + 1) + " / " + paths.size());
        counterText.setVisibility(paths.size() > 1 ? View.VISIBLE : View.GONE);

        new Thread(() -> {
            final Bitmap bmp = decodeSampled(file, 1600, 1600);
            new Handler(Looper.getMainLooper()).post(() -> {
                if (isFinishing()) return;
                loading.setVisibility(View.GONE);
                if (bmp != null) {
                    currentBitmap = bmp;
                    imageView.setImageBitmap(bmp);
                    centerImage(bmp);
                } else {
                    Toast.makeText(ImageViewerActivity.this, R.string.cannot_load_image, Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void centerImage(final Bitmap bmp) {
        imageView.post(() -> {
            int vw = imageView.getWidth();
            int vh = imageView.getHeight();
            if (vw == 0 || vh == 0) return;
            float fit = Math.min((float) vw / bmp.getWidth(), (float) vh / bmp.getHeight());
            float dx = (vw - bmp.getWidth() * fit) / 2f;
            float dy = (vh - bmp.getHeight() * fit) / 2f;
            matrix.reset();
            matrix.postScale(fit, fit);
            matrix.postTranslate(dx, dy);
            imageView.setImageMatrix(matrix);
        });
    }

    private Bitmap decodeSampled(File file, int reqWidth, int reqHeight) {
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            int sample = 1;
            int halfW = opts.outWidth / 2;
            int halfH = opts.outHeight / 2;
            while (halfW / sample >= reqWidth && halfH / sample >= reqHeight) {
                sample *= 2;
            }
            BitmapFactory.Options opts2 = new BitmapFactory.Options();
            opts2.inSampleSize = Math.max(1, sample);
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts2);
        } catch (Exception e) {
            return null;
        }
    }

    private void shareCurrent() {
        if (paths.isEmpty()) return;
        File f = new File(paths.get(index));
        Uri uri = FileOps.uriFor(this, f);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(FileOps.mimeType(f));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(intent, getString(R.string.share)));
    }
}
