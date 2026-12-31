/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.OrientationEventListener;
import android.view.ViewGroup.LayoutParams;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Shows the camera on the LED matrix, so that you can see yourself while the good camera
 * points at you. Tap or press a volume key to take a photo.
 */
public class ViewfinderActivity extends Activity implements Viewfinder.Listener {
    private static final String TAG = "MatrixViewfinder";
    private static final long COUNTDOWN_MS = 3000;
    /** How long of each second the number is shown, the rest shows the camera. */
    private static final long DIGIT_MS = 500;

    private final Runnable mTakePhoto = this::takePhoto;

    private MatrixConnection mMatrix;
    private PreviewView mPreview;
    private TextView mStatus;
    private Viewfinder mViewfinder;
    private OrientationEventListener mOrientationListener;
    private int mOrientation;
    private boolean mFront;
    private boolean mResumed;
    private boolean mClosing;
    private boolean mCounting;
    /** When the photo is taken, 0 if there is no countdown. */
    private volatile long mPhotoTime;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        final LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setBackgroundColor(Color.BLACK);
        final int padding = (int) (24 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding * 2, padding, padding * 2);

        mPreview = new PreviewView(this);
        layout.addView(mPreview, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        mStatus = addText(layout);
        addText(layout).setText(R.string.take_photo);
        final Button button = new Button(this);
        button.setText(R.string.switch_camera);
        button.setOnClickListener(view -> {
            mFront = !mFront;
            stopCamera();
            startCamera(); // waits until the other one is closed
        });
        layout.addView(button, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        layout.setOnClickListener(view -> startCountdown());
        setContentView(layout);

        mMatrix = new MatrixConnection(this, mStatus::setText);
        mOrientationListener = new OrientationEventListener(this) {
            @Override
            public void onOrientationChanged(int degrees) {
                if (degrees != ORIENTATION_UNKNOWN) {
                    mOrientation = (degrees + 45) / 90 * 90 % 360;
                }
            }
        };

        if (!isGranted(Manifest.permission.CAMERA) || !isGranted(MatrixConnection.PERMISSION)) {
            requestPermissions(new String[] {
                    Manifest.permission.CAMERA, MatrixConnection.PERMISSION}, 0);
        }
    }

    // Android calls this again after the permission dialog closes
    @Override
    protected void onResume() {
        super.onResume();
        mResumed = true;
        mOrientationListener.enable();
        mMatrix.open();
        startCamera();
    }

    @Override
    protected void onPause() {
        mResumed = false;
        stopCamera();
        mMatrix.close();
        mOrientationListener.disable();
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            startCountdown();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void startCamera() {
        if (!mResumed || mClosing || mViewfinder != null) {
            return;
        }
        if (!isGranted(Manifest.permission.CAMERA)) {
            mStatus.setText(R.string.no_camera_permission);
            return;
        }
        mViewfinder = new Viewfinder(mFront, this);
        mViewfinder.open(this);
    }

    private void stopCamera() {
        mPreview.removeCallbacks(mTakePhoto);
        mCounting = false;
        mPhotoTime = 0;
        final Viewfinder viewfinder = mViewfinder;
        if (viewfinder != null) {
            mViewfinder = null;
            mClosing = true;
            viewfinder.close(() -> runOnUiThread(() -> {
                mClosing = false;
                startCamera();
            }));
        }
    }

    private void startCountdown() {
        if (mViewfinder == null || mCounting) {
            return;
        }
        mCounting = true;
        mPhotoTime = SystemClock.uptimeMillis() + COUNTDOWN_MS;
        mPreview.postDelayed(mTakePhoto, COUNTDOWN_MS);
    }

    private void takePhoto() {
        mCounting = false;
        mPhotoTime = 0;
        mViewfinder.takePhoto(mOrientation);
    }

    @Override
    public void onFrame(byte[] pixels) {
        final long left = mPhotoTime - SystemClock.uptimeMillis();
        final byte[] frame = left > 0 && left % 1000 >= 1000 - DIGIT_MS
                ? Digits.frame((int) (left / 1000) + 1) : pixels;
        mMatrix.draw(frame);
        runOnUiThread(() -> mPreview.show(frame));
    }

    @Override
    public void onPhoto(byte[] jpeg) {
        final ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME,
                "matrix_" + System.currentTimeMillis() + ".jpg");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES);
        int status = R.string.photo_failed;
        final Uri uri = getContentResolver().insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri != null) {
            try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                out.write(jpeg);
                status = R.string.photo_saved;
            } catch (IOException e) {
                Log.e(TAG, "Could not save the photo", e);
                getContentResolver().delete(uri, null, null);
            }
        }
        final int text = status;
        runOnUiThread(() -> mStatus.setText(text));
    }

    @Override
    public void onError() {
        runOnUiThread(() -> mStatus.setText(R.string.camera_failed));
    }

    private boolean isGranted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private TextView addText(LinearLayout layout) {
        final TextView text = new TextView(this);
        text.setTextSize(16);
        text.setTextColor(Color.WHITE);
        text.setGravity(Gravity.CENTER);
        layout.addView(text);
        return text;
    }
}
