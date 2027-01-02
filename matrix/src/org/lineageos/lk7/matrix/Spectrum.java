/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.media.AudioRecord;
import android.media.audiopolicy.AudioMix;
import android.media.audiopolicy.AudioMixingRule;
import android.media.audiopolicy.AudioPolicy;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.util.Log;

import java.util.List;

/** Shows the spectrum of music and videos while they play. Listens to the playback only. */
final class Spectrum {
    private static final String TAG = "LK7Matrix";

    private static final int SAMPLE_RATE = 44100;
    /** Gives 60 pictures per second. */
    private static final int SAMPLES_PER_FRAME = 735;
    /** Keep listening between two songs. */
    private static final long STOP_DELAY_MS = 2000;

    private final Context mContext;
    private final AudioManager mAudioManager;
    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private final Runnable mStop = this::stopCapture;
    private final AudioManager.AudioPlaybackCallback mPlaybackCallback =
            new AudioManager.AudioPlaybackCallback() {
                @Override
                public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
                    update(configs);
                }
            };

    // Only used on the main thread
    private Capture mCapture;

    Spectrum(Context context) {
        mContext = context;
        mAudioManager = context.getSystemService(AudioManager.class);
    }

    void start() {
        mAudioManager.registerAudioPlaybackCallback(mPlaybackCallback, mHandler);
    }

    void stop() {
        mAudioManager.unregisterAudioPlaybackCallback(mPlaybackCallback);
        mHandler.removeCallbacks(mStop);
        stopCapture();
    }

    /** Call this after a setting has changed. */
    void update() {
        update(mAudioManager.getActivePlaybackConfigurations());
    }

    private void update(List<AudioPlaybackConfiguration> configs) {
        mHandler.removeCallbacks(mStop);
        if (!isMediaPlaying(configs)) {
            mHandler.postDelayed(mStop, STOP_DELAY_MS);
        } else if (Prefs.isAllowed(mContext, Prefs.MUSIC)
                && (mCapture == null || !mCapture.isAlive())) {
            mCapture = new Capture();
            mCapture.start();
        }
    }

    private void stopCapture() {
        if (mCapture != null) {
            mCapture.end();
            mCapture = null;
        }
    }

    private static boolean isMediaPlaying(List<AudioPlaybackConfiguration> configs) {
        for (AudioPlaybackConfiguration config : configs) {
            // Not isActive(), that is false when the volume is 0
            if (config.getPlayerState() == AudioPlaybackConfiguration.PLAYER_STATE_STARTED
                    && config.getAudioAttributes().getUsage() == AudioAttributes.USAGE_MEDIA) {
                return true;
            }
        }
        return false;
    }

    /** Gets a copy of what is played, without changing where it is played. */
    private final class Capture extends Thread {
        private final Object mLock = new Object();
        private boolean mEnded;

        Capture() {
            super("spectrum");
        }

        /** Turns the lights off right away, the thread cleans up by itself. */
        void end() {
            synchronized (mLock) {
                if (!mEnded) {
                    mEnded = true;
                    Matrix.get().stopMusic();
                }
            }
        }

        @Override
        public void run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
            final AudioFormat format = new AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .build();
            final AudioMixingRule rule = new AudioMixingRule.Builder()
                    .addRule(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA).build(),
                            AudioMixingRule.RULE_MATCH_ATTRIBUTE_USAGE)
                    .setTargetMixRole(AudioMixingRule.MIX_ROLE_PLAYERS)
                    .build();
            final AudioMix mix = new AudioMix.Builder(rule)
                    .setFormat(format)
                    .setRouteFlags(AudioMix.ROUTE_FLAG_LOOP_BACK | AudioMix.ROUTE_FLAG_RENDER)
                    .build();
            final AudioPolicy policy = new AudioPolicy.Builder(mContext)
                    .setLooper(Looper.getMainLooper())
                    .addMix(mix)
                    .build();
            if (mAudioManager.registerAudioPolicy(policy) != AudioManager.SUCCESS) {
                Log.e(TAG, "Cannot listen to the music");
                end();
                return;
            }
            AudioRecord record = null;
            try {
                record = policy.createAudioRecordSink(mix);
                if (record == null || record.getState() != AudioRecord.STATE_INITIALIZED) {
                    Log.e(TAG, "Cannot record the music");
                    return;
                }
                record.startRecording();
                Log.i(TAG, "Showing the spectrum of the music");
                show(record);
            } catch (RuntimeException e) {
                Log.e(TAG, "Showing the spectrum failed", e);
            } finally {
                end();
                if (record != null) {
                    record.release();
                }
                mAudioManager.unregisterAudioPolicy(policy);
            }
        }

        private void show(AudioRecord record) {
            final SpectrumBars bars = new SpectrumBars(SAMPLE_RATE);
            final float[] sound = new float[SAMPLES_PER_FRAME];
            // Also ends when it is turned off in the settings or when the night starts
            while (Prefs.isAllowed(mContext, Prefs.MUSIC)) {
                final int count =
                        record.read(sound, 0, sound.length, AudioRecord.READ_BLOCKING);
                if (count <= 0) {
                    Log.w(TAG, "No more music: " + count);
                    return;
                }
                final byte[] pixels = bars.next(sound, count);
                synchronized (mLock) {
                    if (mEnded) {
                        return;
                    }
                    Matrix.get().drawMusic(pixels, Prefs.brightness(mContext));
                }
            }
        }
    }
}
