package com.moony6hp.sonnler;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Turns the screen itself into a full-bleed RGB light: solid color, a
 * rotating rainbow cycle, or a strobe. Purely a screen trick - there is no
 * public, no-root API for a device's physical notification LED color on
 * most hardware, so this is the honest, universal way to get colored light
 * out of any phone or headset screen (Quest included).
 */
public class RgbLightActivity extends Activity {

    private static final int[] PRESETS = {
            Color.parseColor("#FF0000"), Color.parseColor("#FF7F00"), Color.parseColor("#FFFF00"),
            Color.parseColor("#00FF00"), Color.parseColor("#00FFFF"), Color.parseColor("#0000FF"),
            Color.parseColor("#8B00FF"), Color.parseColor("#FFFFFF"), Color.parseColor("#FF00AA")
    };

    private static final int MODE_SOLID = 0;
    private static final int MODE_CYCLE = 1;
    private static final int MODE_STROBE = 2;

    private View root;
    private View controls;
    private int mode = MODE_SOLID;
    private int solidColor = PRESETS[0];
    private float hue = 0f;
    private boolean strobeOn = true;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (mode == MODE_CYCLE) {
                hue = (hue + 3f) % 360f;
                root.setBackgroundColor(Color.HSVToColor(new float[]{hue, 1f, 1f}));
                handler.postDelayed(this, 40);
            } else if (mode == MODE_STROBE) {
                strobeOn = !strobeOn;
                root.setBackgroundColor(strobeOn ? solidColor : Color.BLACK);
                handler.postDelayed(this, 120);
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_rgb_light);

        getWindow().setFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = 1f;
        getWindow().setAttributes(lp);

        root = findViewById(R.id.rgb_root);
        controls = findViewById(R.id.rgb_controls);

        LinearLayout swatches = findViewById(R.id.rgb_swatches);
        for (final int color : PRESETS) {
            swatches.addView(buildSwatch(color));
        }

        findViewById(R.id.btn_mode_solid).setOnClickListener(v -> setMode(MODE_SOLID));
        findViewById(R.id.btn_mode_cycle).setOnClickListener(v -> setMode(MODE_CYCLE));
        findViewById(R.id.btn_mode_strobe).setOnClickListener(v -> setMode(MODE_STROBE));

        root.setOnClickListener(v -> toggleControls());

        setMode(MODE_SOLID);
    }

    private View buildSwatch(final int color) {
        FrameLayout swatch = new FrameLayout(this);
        swatch.setBackgroundColor(color);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(40), dp(40));
        lp.setMargins(dp(4), 0, dp(4), 0);
        swatch.setLayoutParams(lp);
        swatch.setOnClickListener(v -> {
            solidColor = color;
            setMode(MODE_SOLID);
        });
        return swatch;
    }

    private void setMode(int newMode) {
        mode = newMode;
        handler.removeCallbacks(tick);
        if (mode == MODE_SOLID) {
            root.setBackgroundColor(solidColor);
        } else {
            handler.post(tick);
        }
    }

    private void toggleControls() {
        controls.setVisibility(controls.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(tick);
    }
}
