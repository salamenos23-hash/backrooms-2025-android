package com.moony6hp.filemanager;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Random;

public class AudioPlayerActivity extends Activity {

    private MediaPlayer mediaPlayer;
    private ImageView disc;
    private TextView title, subtitle, timeCurrent, timeTotal;
    private SeekBar seekBar;
    private ImageButton playPause;
    private LinearLayout eqRow;
    private View[] eqBars;

    private ArrayList<String> paths;
    private int index;
    private boolean userSeeking = false;
    private ObjectAnimator discAnimator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (isPlayingSafe() && !userSeeking) {
                int pos = mediaPlayer.getCurrentPosition();
                seekBar.setProgress(pos);
                timeCurrent.setText(DateUtils.formatElapsedTime(pos / 1000));
            }
            handler.postDelayed(this, 300);
        }
    };

    private final Runnable eqRunnable = new Runnable() {
        @Override
        public void run() {
            boolean playing = isPlayingSafe();
            int minH = dp(4);
            int maxH = dp(playing ? 46 : 6);
            for (View bar : eqBars) {
                int h = playing ? (minH + random.nextInt(Math.max(1, maxH - minH))) : minH;
                ViewGroup.LayoutParams lp = bar.getLayoutParams();
                lp.height = h;
                bar.setLayoutParams(lp);
            }
            handler.postDelayed(this, 150);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_audio_player);

        disc = findViewById(R.id.disc_art);
        title = findViewById(R.id.title);
        subtitle = findViewById(R.id.subtitle);
        timeCurrent = findViewById(R.id.time_current);
        timeTotal = findViewById(R.id.time_total);
        seekBar = findViewById(R.id.seek_bar);
        playPause = findViewById(R.id.play_pause);
        ImageButton prevButton = findViewById(R.id.prev_button);
        ImageButton nextButton = findViewById(R.id.next_button);
        ImageButton backButton = findViewById(R.id.back_button);
        eqRow = findViewById(R.id.eq_row);

        backButton.setOnClickListener(v -> finish());
        playPause.setOnClickListener(v -> togglePlay());
        prevButton.setOnClickListener(v -> playAt(index - 1));
        nextButton.setOnClickListener(v -> playAt(index + 1));

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) timeCurrent.setText(DateUtils.formatElapsedTime(progress / 1000));
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                userSeeking = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                userSeeking = false;
                if (mediaPlayer != null) mediaPlayer.seekTo(sb.getProgress());
            }
        });

        buildEqBars();

        discAnimator = ObjectAnimator.ofFloat(disc, View.ROTATION, 0f, 360f);
        discAnimator.setDuration(9000);
        discAnimator.setRepeatCount(ValueAnimator.INFINITE);
        discAnimator.setInterpolator(new LinearInterpolator());

        paths = getIntent().getStringArrayListExtra("paths");
        index = getIntent().getIntExtra("index", 0);
        if (paths == null) paths = new ArrayList<>();

        playAt(index);
        handler.post(progressRunnable);
        handler.post(eqRunnable);
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void buildEqBars() {
        int count = 20;
        eqBars = new View[count];
        for (int i = 0; i < count; i++) {
            View bar = new View(this);
            bar.setBackgroundResource(R.drawable.bg_eq_bar);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(4), dp(4));
            lp.setMarginStart(dp(2));
            lp.setMarginEnd(dp(2));
            lp.gravity = Gravity.BOTTOM;
            bar.setLayoutParams(lp);
            eqRow.addView(bar);
            eqBars[i] = bar;
        }
    }

    private boolean isPlayingSafe() {
        try {
            return mediaPlayer != null && mediaPlayer.isPlaying();
        } catch (IllegalStateException e) {
            return false;
        }
    }

    private void playAt(int newIndex) {
        if (paths.isEmpty() || newIndex < 0 || newIndex >= paths.size()) return;
        index = newIndex;
        File file = new File(paths.get(index));
        title.setText(stripExtension(file.getName()));
        File parent = file.getParentFile();
        subtitle.setText(parent != null ? parent.getName() : "");

        releasePlayer();
        mediaPlayer = new MediaPlayer();
        try {
            mediaPlayer.setDataSource(file.getAbsolutePath());
            mediaPlayer.setOnPreparedListener(mp -> {
                seekBar.setMax(mp.getDuration());
                timeTotal.setText(DateUtils.formatElapsedTime(mp.getDuration() / 1000));
                mp.start();
                playPause.setImageResource(R.drawable.ic_pause);
                discAnimator.start();
            });
            mediaPlayer.setOnCompletionListener(mp -> {
                if (index + 1 < paths.size()) {
                    playAt(index + 1);
                } else {
                    playPause.setImageResource(R.drawable.ic_play);
                    discAnimator.pause();
                }
            });
            mediaPlayer.setOnErrorListener((mp, what, extra) -> {
                Toast.makeText(this, R.string.cannot_play_file, Toast.LENGTH_SHORT).show();
                return true;
            });
            mediaPlayer.prepareAsync();
        } catch (IOException e) {
            Toast.makeText(this, R.string.cannot_play_file, Toast.LENGTH_SHORT).show();
        }
    }

    private String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private void togglePlay() {
        if (mediaPlayer == null) return;
        if (isPlayingSafe()) {
            mediaPlayer.pause();
            playPause.setImageResource(R.drawable.ic_play);
            discAnimator.pause();
        } else {
            mediaPlayer.start();
            playPause.setImageResource(R.drawable.ic_pause);
            discAnimator.resume();
        }
    }

    private void releasePlayer() {
        if (mediaPlayer != null) {
            try {
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (discAnimator != null) discAnimator.cancel();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(progressRunnable);
        handler.removeCallbacks(eqRunnable);
        releasePlayer();
    }
}
