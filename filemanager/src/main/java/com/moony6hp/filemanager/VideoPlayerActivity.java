package com.moony6hp.filemanager;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.VideoView;

import java.io.File;
import java.util.ArrayList;

public class VideoPlayerActivity extends Activity {

    private VideoView videoView;
    private ProgressBar loading;
    private SeekBar seekBar;
    private TextView timeCurrent, timeTotal, filenameText, counterText;
    private ImageButton playPause;
    private View topBar, bottomBar;

    private ArrayList<String> paths;
    private int index;
    private boolean userSeeking = false;
    private boolean chromeVisible = true;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final Runnable progressRunnable = new Runnable() {
        @Override
        public void run() {
            if (videoView != null && videoView.isPlaying() && !userSeeking) {
                int pos = videoView.getCurrentPosition();
                seekBar.setProgress(pos);
                timeCurrent.setText(DateUtils.formatElapsedTime(pos / 1000));
            }
            handler.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_video_player);

        videoView = findViewById(R.id.video_view);
        loading = findViewById(R.id.loading);
        seekBar = findViewById(R.id.seek_bar);
        timeCurrent = findViewById(R.id.time_current);
        timeTotal = findViewById(R.id.time_total);
        filenameText = findViewById(R.id.filename);
        counterText = findViewById(R.id.counter);
        playPause = findViewById(R.id.play_pause);
        ImageButton prevButton = findViewById(R.id.prev_button);
        ImageButton nextButton = findViewById(R.id.next_button);
        ImageButton backButton = findViewById(R.id.back_button);
        topBar = findViewById(R.id.top_bar);
        bottomBar = findViewById(R.id.bottom_bar);

        paths = getIntent().getStringArrayListExtra("paths");
        index = getIntent().getIntExtra("index", 0);
        if (paths == null) paths = new ArrayList<>();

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
                videoView.seekTo(sb.getProgress());
            }
        });

        findViewById(R.id.root).setOnClickListener(v -> toggleChrome());

        playAt(index);
    }

    private void toggleChrome() {
        chromeVisible = !chromeVisible;
        float a = chromeVisible ? 1f : 0f;
        topBar.animate().alpha(a).setDuration(200).start();
        bottomBar.animate().alpha(a).setDuration(200).start();
    }

    private void playAt(int newIndex) {
        if (paths.isEmpty() || newIndex < 0 || newIndex >= paths.size()) return;
        index = newIndex;
        File file = new File(paths.get(index));
        filenameText.setText(file.getName());
        counterText.setText((index + 1) + " / " + paths.size());
        counterText.setVisibility(paths.size() > 1 ? View.VISIBLE : View.GONE);
        loading.setVisibility(View.VISIBLE);
        videoView.setVideoPath(file.getAbsolutePath());
        videoView.setOnPreparedListener(mp -> {
            loading.setVisibility(View.GONE);
            seekBar.setMax(videoView.getDuration());
            timeTotal.setText(DateUtils.formatElapsedTime(videoView.getDuration() / 1000));
            videoView.start();
            playPause.setImageResource(R.drawable.ic_pause);
            handler.post(progressRunnable);
        });
        videoView.setOnCompletionListener(mp -> {
            if (index + 1 < paths.size()) playAt(index + 1);
            else playPause.setImageResource(R.drawable.ic_play);
        });
        videoView.setOnErrorListener((mp, what, extra) -> {
            loading.setVisibility(View.GONE);
            Toast.makeText(this, R.string.cannot_play_file, Toast.LENGTH_SHORT).show();
            return true;
        });
    }

    private void togglePlay() {
        if (videoView.isPlaying()) {
            videoView.pause();
            playPause.setImageResource(R.drawable.ic_play);
        } else {
            videoView.start();
            playPause.setImageResource(R.drawable.ic_pause);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (videoView.isPlaying()) videoView.pause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(progressRunnable);
    }
}
