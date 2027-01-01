/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.os.ServiceManager;
import android.os.SharedMemory;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.util.Log;

import vendor.hardware.tranled.ITranLed;
import vendor.hardware.tranled.TranLedColor;
import vendor.hardware.tranled.TranLedEvent;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shows the animations stored in /odm/etc/led and live frames from apps or music through
 * the stock HAL. An animation interrupts live frames, which continue after it.
 */
final class Matrix {
    private static final String TAG = "LK7Matrix";
    private static final String SERVICE = "vendor.hardware.tranled.ITranLed/default";

    // Effect ids from /odm/etc/led/tran_led.xml
    static final int EFFECT_NOTIFICATION = 18;
    static final int EFFECT_MISSED_CALL = 19;
    static final int EFFECT_CALL = 42;
    static final int EFFECT_CHARGING = 48;
    private static final int EFFECT_OFF = 0;

    // TranLedEvent.Handler tells the HAL which fields are set
    private static final int HAS_ID = 1;
    private static final int HAS_BRIGHTNESS = 1 << 2;
    private static final int HAS_LOOP = 1 << 3;
    private static final int HAS_BATTERY = 1 << 9;

    private static final int LOOP_ONCE = 1;
    private static final int LOOP_FOREVER = 255;

    // The longest animation that is played once
    static final long EFFECT_DURATION_MS = 4000;
    private static final long FOREVER = Long.MAX_VALUE;

    // Commands for TranLedCtrl()
    private static final int[] LIVE_START = {3, 1};
    private static final int[] LIVE_END = {3, 0};

    /** Turn the lights off when an app stops drawing without closing its session. */
    private static final long LIVE_TIMEOUT_MS = 10000;

    static final int SIZE = 15;
    static final int LED_COUNT = 177;
    /** The matrix is round: how many positions have no LED on each side of a row. */
    static final int[] ROW_INSETS = {5, 3, 2, 1, 1, 0, 0, 0, 0, 0, 1, 1, 2, 3, 5};

    private static final Matrix sInstance = new Matrix();

    private final Handler mHandler;
    /** The newest frame that is not shown yet. Older ones are skipped. */
    private final AtomicReference<Frame> mNextFrame = new AtomicReference<>();
    private final Runnable mLiveTimeout = this::endLive;
    /** Music only shows while no app is drawing. */
    private boolean mAppDrawing;

    // Only used on the handler thread
    private ITranLed mHal;
    private List<ByteBuffer> mBuffers;
    private int mNextBuffer;
    private boolean mLive;
    private long mEffectEnd;

    private record Frame(byte[] pixels, int brightness) {}

    static Matrix get() {
        return sInstance;
    }

    private Matrix() {
        final HandlerThread thread = new HandlerThread(TAG);
        thread.start();
        mHandler = new Handler(thread.getLooper());
    }

    void play(int effect, int brightness) {
        play(event(effect, brightness, LOOP_ONCE), EFFECT_DURATION_MS);
    }

    void playForever(int effect, int brightness) {
        play(event(effect, brightness, LOOP_FOREVER), FOREVER);
    }

    void playBattery(int effect, int brightness, int level) {
        final TranLedEvent event = event(effect, brightness, LOOP_ONCE);
        event.Handler |= HAS_BATTERY;
        event.BatteryLevel = level;
        play(event, EFFECT_DURATION_MS);
    }

    /** Ends an animation. Live frames continue. */
    void stop() {
        mHandler.post(() -> {
            mEffectEnd = 0;
            call(hal -> hal.TranSetEffect(offEvent()));
        });
    }

    /** Shows a frame of an app, see {@link #draw}. */
    synchronized void drawApp(byte[] pixels, int brightness) {
        mAppDrawing = true;
        draw(pixels, brightness);
    }

    synchronized void stopApp() {
        if (mAppDrawing) {
            mAppDrawing = false;
            stopDrawing();
        }
    }

    /** Shows a frame of the music, see {@link #draw}. */
    synchronized void drawMusic(byte[] pixels, int brightness) {
        if (!mAppDrawing) {
            draw(pixels, brightness);
        }
    }

    synchronized void stopMusic() {
        if (!mAppDrawing) {
            stopDrawing();
        }
    }

    /**
     * Shows a frame, unless an animation is running.
     *
     * @param pixels 15x15 brightness values, row by row
     * @param brightness 0 to 255, scales the pixels
     */
    private void draw(byte[] pixels, int brightness) {
        if (mNextFrame.getAndSet(new Frame(pixels, brightness)) == null) {
            mHandler.post(this::showNextFrame);
        }
    }

    /** Ends live frames and turns them off. */
    private void stopDrawing() {
        mNextFrame.set(null);
        mHandler.post(this::endLive);
    }

    /** Converts a 15x15 grid to what the LED controller expects: only the real LEDs. */
    static void pack(byte[] pixels, int brightness, ByteBuffer out) {
        int position = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = ROW_INSETS[y]; x < SIZE - ROW_INSETS[y]; x++) {
                final int value = pixels[y * SIZE + x] & 0xff;
                out.put(position++, (byte) (value * brightness / 255));
            }
        }
    }

    private void play(TranLedEvent event, long duration) {
        mHandler.post(() -> {
            leaveLiveMode();
            mEffectEnd = duration == FOREVER
                    ? FOREVER : SystemClock.uptimeMillis() + duration;
            call(hal -> {
                if (!hal.TranSetEffect(event)) {
                    Log.w(TAG, "HAL refused effect " + event.Effect_id);
                }
            });
        });
    }

    private void showNextFrame() {
        final Frame frame = mNextFrame.getAndSet(null);
        if (frame == null || SystemClock.uptimeMillis() < mEffectEnd) {
            return;
        }
        call(hal -> {
            if (mBuffers == null) {
                mBuffers = mapBuffers(hal);
            }
            if (!mLive) {
                hal.TranLedCtrl(LIVE_START);
                mLive = true;
            }
            pack(frame.pixels, frame.brightness, mBuffers.get(mNextBuffer));
            // The second number is the buffer, the HAL ignores the first one
            hal.notifyDataAvailable(new int[] {0, mNextBuffer});
            mNextBuffer = (mNextBuffer + 1) % mBuffers.size();
        });
        mHandler.removeCallbacks(mLiveTimeout);
        mHandler.postDelayed(mLiveTimeout, LIVE_TIMEOUT_MS);
    }

    private void endLive() {
        if (mLive) {
            leaveLiveMode();
            call(hal -> hal.TranSetEffect(offEvent()));
        }
    }

    private void leaveLiveMode() {
        mHandler.removeCallbacks(mLiveTimeout);
        if (mLive) {
            mLive = false;
            call(hal -> hal.TranLedCtrl(LIVE_END));
        }
    }

    private static List<ByteBuffer> mapBuffers(ITranLed hal)
            throws RemoteException, ErrnoException {
        final List<ByteBuffer> buffers = new ArrayList<>();
        // This call creates the buffers, so it has to come first
        final List<ParcelFileDescriptor> fds = hal.getRingBuffer().dataFds;
        final int size = hal.getRingBufferInfo().frameSize;
        if (fds.isEmpty() || size < LED_COUNT) {
            throw new IllegalStateException(fds.size() + " buffers of " + size + " bytes");
        }
        for (ParcelFileDescriptor fd : fds) {
            // The mapping stays valid after the file is closed
            try (SharedMemory memory = SharedMemory.fromFileDescriptor(fd)) {
                buffers.add(memory.mapReadWrite());
            }
        }
        return buffers;
    }

    private static TranLedEvent event(int effect, int brightness, int loop) {
        final TranLedEvent event = new TranLedEvent();
        event.Handler = HAS_ID | HAS_BRIGHTNESS | HAS_LOOP;
        event.Effect_id = effect;
        // The stock framework also sends one empty entry when there is no color
        event.LedColor = List.of(new TranLedColor());
        event.Brightness = brightness;
        event.Loop = loop;
        return event;
    }

    private static TranLedEvent offEvent() {
        final TranLedEvent event = event(EFFECT_OFF, 0, 0);
        event.Handler = HAS_ID;
        return event;
    }

    private interface HalCall {
        void run(ITranLed hal) throws RemoteException, ErrnoException;
    }

    private void call(HalCall call) {
        if (mHal == null) {
            final IBinder binder = ServiceManager.checkService(SERVICE);
            mHal = ITranLed.Stub.asInterface(binder);
        }
        if (mHal == null) {
            Log.e(TAG, "LED HAL is not running");
            return;
        }
        try {
            call.run(mHal);
        } catch (RemoteException | ErrnoException | RuntimeException e) {
            Log.e(TAG, "LED HAL call failed", e);
            // Start over with the next call, the HAL may have restarted
            mHal = null;
            mBuffers = null;
            mNextBuffer = 0;
            mLive = false;
        }
    }
}
