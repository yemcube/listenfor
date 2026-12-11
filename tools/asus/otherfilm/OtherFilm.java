package com.example.otherfilm;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.VideoView;

/**
 * A stand-in for a streaming app in tests: a fullscreen landscape film that pauses when another app
 * takes audio focus or presses the media pause key, and logs every touch that reaches it.
 *
 * `--ez orient true` follows the phone's rotation instead of staying landscape.
 */
public class OtherFilm extends Activity {
    private VideoView video;
    private TextView state;
    private MediaSession session;
    private boolean userPaused;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (getIntent().getBooleanExtra("orient", false)) {
            setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
        }
        FrameLayout root = new FrameLayout(this);
        video = new VideoView(this);
        video.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        state = new TextView(this);
        state.setTextColor(0xffffffff);
        state.setTextSize(14);
        state.setShadowLayer(6, 0, 1, 0xff000000);
        state.setPadding(64, 0, 0, 40);
        root.addView(state, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT));
        setContentView(root);

        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build();
        AudioManager audio = getSystemService(AudioManager.class);
        audio.requestAudioFocus(new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change -> {
                    Log.i("OtherFilm", "focus " + change);
                    if (change == AudioManager.AUDIOFOCUS_GAIN) { if (!userPaused) play(); }
                    else if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) pause();
                })
                .build());

        session = new MediaSession(this, "OtherFilm");
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPause() { Log.i("OtherFilm", "media pause"); userPaused = true; pause(); }
            @Override public void onPlay() { userPaused = false; play(); }
        });
        session.setActive(true);

        video.setVideoURI(Uri.parse("android.resource://" + getPackageName() + "/raw/film"));
        video.setOnPreparedListener(player -> { player.setLooping(true); play(); });
    }

    private void play() {
        video.start();
        report(PlaybackState.STATE_PLAYING, "▶  Playing");
    }

    private void pause() {
        video.pause();
        report(PlaybackState.STATE_PAUSED, "❚❚  Paused");
    }

    private void report(int playback, String words) {
        state.setText(words);
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE)
                .setState(playback, video.getCurrentPosition(), 1f)
                .build());
        Log.i("OtherFilm", words);
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        Log.i("OtherFilm", "window focus " + focused);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            Log.i("OtherFilm", "touch " + Math.round(event.getRawX()) + "," + Math.round(event.getRawY())
                    + " obscured=" + ((event.getFlags() & (MotionEvent.FLAG_WINDOW_IS_OBSCURED
                    | MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED)) != 0));
        }
        return super.dispatchTouchEvent(event);
    }
}
