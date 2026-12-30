package com.moony6hp.filemanager;

import android.animation.ObjectAnimator;
import android.app.Activity;
import android.content.Intent;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

public class SplashActivity extends Activity {

    private static final long SPLASH_DURATION_MS = 10000;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        final TextView title = findViewById(R.id.splash_title);
        final ImageView logo = findViewById(R.id.logo_image);
        final ProgressBar progress = findViewById(R.id.splash_progress);

        title.post(() -> {
            int w = title.getWidth();
            if (w <= 0) return;
            Shader shader = new LinearGradient(0, 0, w, 0,
                    new int[]{getColor(R.color.primary_purple), getColor(R.color.accent_magenta), getColor(R.color.accent_cyan)},
                    null, Shader.TileMode.CLAMP);
            title.getPaint().setShader(shader);
            title.invalidate();
        });

        ObjectAnimator pulseX = ObjectAnimator.ofFloat(logo, View.SCALE_X, 1f, 1.08f, 1f);
        ObjectAnimator pulseY = ObjectAnimator.ofFloat(logo, View.SCALE_Y, 1f, 1.08f, 1f);
        pulseX.setDuration(1800);
        pulseY.setDuration(1800);
        pulseX.setRepeatCount(ObjectAnimator.INFINITE);
        pulseY.setRepeatCount(ObjectAnimator.INFINITE);
        pulseX.start();
        pulseY.start();

        ObjectAnimator progressAnim = ObjectAnimator.ofInt(progress, "progress", 0, 100);
        progressAnim.setDuration(SPLASH_DURATION_MS);
        progressAnim.start();

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (isFinishing()) return;
            startActivity(new Intent(SplashActivity.this, MainActivity.class));
            overridePendingTransition(R.anim.fade_in, R.anim.fade_out);
            finish();
        }, SPLASH_DURATION_MS);
    }
}
