package com.littyl.mictaker;

import android.app.Activity;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.widget.TextView;

/**
 * Records while it is on screen, as a voice recorder or messenger would. Android gives the app in
 * front the microphone and silences the background one.
 *
 *   adb shell am start -n com.littyl.mictaker/.TakeActivity --ei seconds 20
 */
public final class TakeActivity extends Activity {
    private volatile boolean running;
    private Thread reader;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText("Mic taker is recording");
        text.setTextSize(28);
        text.setPadding(60, 300, 60, 60);
        setContentView(text);
    }

    @Override
    protected void onResume() {
        super.onResume();
        final int seconds = getIntent().getIntExtra("seconds", 15);
        running = true;
        reader = new Thread(() -> {
            int rate = 16000;
            AudioRecord recorder = new AudioRecord(MediaRecorder.AudioSource.CAMCORDER, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, rate);
            short[] buffer = new short[rate / 10];
            recorder.startRecording();
            long until = System.currentTimeMillis() + seconds * 1000L;
            while (running && System.currentTimeMillis() < until) recorder.read(buffer, 0, buffer.length);
            recorder.release();
            runOnUiThread(this::finish);
        });
        reader.start();
    }

    @Override
    protected void onPause() {
        running = false;
        super.onPause();
    }
}
