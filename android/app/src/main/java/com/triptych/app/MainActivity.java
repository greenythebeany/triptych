package com.triptych.app;

import android.content.Context;
import android.media.AudioManager;
import android.os.Bundle;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        registerPlugin(NativePlayerPlugin.class);
        registerPlugin(LoudnessPlugin.class);
        registerPlugin(SystemVolumePlugin.class);
        registerPlugin(LocalMusicPlugin.class);
        registerPlugin(PowerSaverPlugin.class);
        super.onCreate(savedInstanceState);

        // The WebView's <audio> playback otherwise runs without ever
        // claiming the music audio stream, which on many devices leaves it
        // noticeably quieter than native apps at the same hardware volume
        // (hardware volume keys and any system loudness handling target
        // STREAM_MUSIC, not whatever stream Chromium picks by default).
        AudioManager audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (audioManager != null) {
            setVolumeControlStream(AudioManager.STREAM_MUSIC);
        }

        // Audio focus belongs to the ExoPlayer in PlaybackService.java
        // (it pauses, ducks and resumes by itself); LoudnessPlugin used to
        // ask for it on behalf of the WebView's <audio>.

        // Volume boosting is handled by LoudnessPlugin instead of here — an
        // always-on LoudnessEnhancer used to live in this file, but it broke
        // Bluetooth AVRCP volume sync on at least one car head unit, so it's
        // now a single fixed-gain attempt tied to actual playback starting
        // rather than something that runs unconditionally from launch.
    }
}
