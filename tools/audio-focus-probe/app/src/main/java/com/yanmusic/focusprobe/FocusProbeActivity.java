package com.yanmusic.focusprobe;

import android.app.Activity;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * 测试辅助工具：不带播放功能的音频焦点占用者。
 * 用于模拟电话/导航/其他媒体暂时或长期抢占音频焦点；不是 YanMusic 的组成部分。
 */
public class FocusProbeActivity extends Activity {
    private static final String TAG = "YanFocusProbe";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private AudioManager audioManager;
    private AudioFocusRequest request;
    private final AudioManager.OnAudioFocusChangeListener listener = change -> {
        Log.i(TAG, "focus change=" + change);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        applyIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyIntent(intent);
    }

    private void applyIntent(Intent intent) {
        String mode = intent.getStringExtra("mode");
        if (mode == null) return;
        int seconds = intent.getIntExtra("seconds", 0);
        abandon();
        int gain;
        if ("duck".equals(mode)) {
            gain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK;
            if (seconds <= 0) seconds = 4;
        } else if ("transient".equals(mode)) {
            gain = AudioManager.AUDIOFOCUS_GAIN_TRANSIENT;
            if (seconds <= 0) seconds = 8;
        } else if ("gain".equals(mode)) {
            gain = AudioManager.AUDIOFOCUS_GAIN;
        } else {
            Log.i(TAG, "unknown mode=" + mode);
            return;
        }
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build();
        request = new AudioFocusRequest.Builder(gain)
                .setAudioAttributes(attributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(listener)
                .build();
        int result = audioManager.requestAudioFocus(request);
        Log.i(TAG, "request mode=" + mode + " seconds=" + seconds + " result=" + result);
        if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED && seconds > 0) {
            handler.postDelayed(this::abandon, seconds * 1000L);
        }
    }

    private void abandon() {
        handler.removeCallbacksAndMessages(null);
        if (request != null) {
            audioManager.abandonAudioFocusRequest(request);
            request = null;
            Log.i(TAG, "abandoned");
        }
    }

    @Override
    protected void onDestroy() {
        abandon();
        super.onDestroy();
    }
}
