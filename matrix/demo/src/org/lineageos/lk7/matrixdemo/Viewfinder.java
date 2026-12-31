/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrixdemo;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.OutputConfiguration;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;

import java.nio.ByteBuffer;
import java.util.List;

/** Reads small pictures from a camera, and takes photos. Make a new one to use it again. */
class Viewfinder {
    private static final String TAG = "MatrixViewfinder";
    private static final int MIN_HEIGHT = 240;

    /** All methods are called on the camera thread. */
    interface Listener {
        void onFrame(byte[] pixels);

        void onPhoto(byte[] jpeg);

        void onError();
    }

    private final Listener mListener;
    private final boolean mFront;
    private final FrameScaler mScaler = new FrameScaler();
    private final HandlerThread mThread = new HandlerThread(TAG);
    private Handler mHandler;

    private ImageReader mFrames;
    private ImageReader mPhotos;
    private CameraDevice mCamera;
    private CameraCaptureSession mSession;
    private int mSensorOrientation;
    /** From the request to open the camera until Android says that it is closed. */
    private boolean mInUse;
    private boolean mClosed;
    private Runnable mWhenClosed;

    Viewfinder(boolean front, Listener listener) {
        mFront = front;
        mListener = listener;
    }

    void open(Context context) {
        mThread.start();
        mHandler = new Handler(mThread.getLooper());
        mHandler.post(() -> {
            try {
                openCamera(context.getSystemService(CameraManager.class));
            } catch (CameraAccessException | SecurityException | IllegalArgumentException e) {
                fail("Could not open the camera", e);
            }
        });
    }

    /**
     * @param whenClosed called on the camera thread. Only one camera can be open, so wait
     *                   for this before opening the next one.
     */
    void close(Runnable whenClosed) {
        mHandler.post(() -> {
            mClosed = true;
            mWhenClosed = whenClosed;
            if (!mInUse) {
                finish();
            } else if (mCamera != null) {
                mCamera.close();
            } // else onOpened() closes it
        });
    }

    private void finish() {
        if (mFrames != null) {
            mFrames.close();
            mPhotos.close();
        }
        mThread.quitSafely();
        mWhenClosed.run();
    }

    /** @param deviceOrientation how far the phone is turned clockwise: 0, 90, 180 or 270 */
    void takePhoto(int deviceOrientation) {
        mHandler.post(() -> {
            if (mClosed || mSession == null) {
                return;
            }
            try {
                final CaptureRequest.Builder request =
                        mCamera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                request.addTarget(mPhotos.getSurface());
                final int turn = mFront ? -deviceOrientation : deviceOrientation;
                request.set(CaptureRequest.JPEG_ORIENTATION,
                        (mSensorOrientation + turn + 360) % 360);
                mSession.capture(request.build(), null, mHandler);
            } catch (CameraAccessException | IllegalStateException e) {
                fail("Could not take a photo", e);
            }
        });
    }

    private void openCamera(CameraManager manager) throws CameraAccessException {
        final int facing = mFront ? CameraCharacteristics.LENS_FACING_FRONT
                : CameraCharacteristics.LENS_FACING_BACK;
        for (String id : manager.getCameraIdList()) {
            final CameraCharacteristics info = manager.getCameraCharacteristics(id);
            final StreamConfigurationMap sizes =
                    info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (info.get(CameraCharacteristics.LENS_FACING) != facing || sizes == null) {
                continue;
            }
            mSensorOrientation = info.get(CameraCharacteristics.SENSOR_ORIENTATION);

            final Size photo = largest(sizes.getOutputSizes(ImageFormat.JPEG));
            final Size frame = smallest(sizes.getOutputSizes(ImageFormat.YUV_420_888), photo);
            mFrames = ImageReader.newInstance(frame.getWidth(), frame.getHeight(),
                    ImageFormat.YUV_420_888, 2);
            mFrames.setOnImageAvailableListener(this::onFrame, mHandler);
            mPhotos = ImageReader.newInstance(photo.getWidth(), photo.getHeight(),
                    ImageFormat.JPEG, 2);
            mPhotos.setOnImageAvailableListener(this::onPhoto, mHandler);
            Log.i(TAG, "Camera " + id + ", frames " + frame + ", photos " + photo);
            manager.openCamera(id, mCameraCallback, mHandler);
            mInUse = true;
            return;
        }
        fail("No camera", null);
    }

    private final CameraDevice.StateCallback mCameraCallback = new CameraDevice.StateCallback() {
        @Override
        public void onOpened(CameraDevice camera) {
            if (mClosed) {
                camera.close();
                return;
            }
            mCamera = camera;
            try {
                camera.createCaptureSession(new SessionConfiguration(
                        SessionConfiguration.SESSION_REGULAR,
                        List.of(new OutputConfiguration(mFrames.getSurface()),
                                new OutputConfiguration(mPhotos.getSurface())),
                        mHandler::post, mSessionCallback));
            } catch (CameraAccessException | IllegalStateException e) {
                fail("Could not start the camera", e);
            }
        }

        @Override
        public void onClosed(CameraDevice camera) {
            mInUse = false;
            if (mClosed) {
                finish();
            }
        }

        @Override
        public void onDisconnected(CameraDevice camera) {
            camera.close();
            fail("Another app took the camera", null);
        }

        @Override
        public void onError(CameraDevice camera, int error) {
            camera.close();
            fail("Camera error " + error, null);
        }
    };

    private final CameraCaptureSession.StateCallback mSessionCallback =
            new CameraCaptureSession.StateCallback() {
        @Override
        public void onConfigured(CameraCaptureSession session) {
            if (mClosed) {
                return;
            }
            try {
                final CaptureRequest.Builder request =
                        mCamera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                request.addTarget(mFrames.getSurface());
                session.setRepeatingRequest(request.build(), null, mHandler);
                mSession = session;
            } catch (CameraAccessException | IllegalStateException e) {
                fail("Could not start the camera", e);
            }
        }

        @Override
        public void onConfigureFailed(CameraCaptureSession session) {
            fail("The camera refused the picture sizes", null);
        }
    };

    private void onFrame(ImageReader reader) {
        if (mClosed) {
            return;
        }
        try (Image image = reader.acquireLatestImage()) {
            if (image == null) {
                return;
            }
            final Image.Plane luma = image.getPlanes()[0];
            // Seen from the back of the phone, the back camera works like a mirror and
            // the front camera like a window
            mListener.onFrame(mScaler.scale(luma.getBuffer(), luma.getRowStride(),
                    luma.getPixelStride(), image.getWidth(), image.getHeight(),
                    mSensorOrientation, !mFront));
        }
    }

    private void onPhoto(ImageReader reader) {
        if (mClosed) {
            return;
        }
        try (Image image = reader.acquireNextImage()) {
            if (image == null) {
                return;
            }
            final ByteBuffer buffer = image.getPlanes()[0].getBuffer();
            final byte[] jpeg = new byte[buffer.remaining()];
            buffer.get(jpeg);
            mListener.onPhoto(jpeg);
        }
    }

    private void fail(String message, Exception e) {
        Log.e(TAG, message, e);
        if (!mClosed) {
            mListener.onError();
        }
    }

    private static Size largest(Size[] sizes) {
        Size best = sizes[0];
        for (Size size : sizes) {
            if (area(size) > area(best)) {
                best = size;
            }
        }
        return best;
    }

    /** The smallest size that is good enough and has about the same shape as a photo. */
    private static Size smallest(Size[] sizes, Size photo) {
        final double shape = (double) photo.getWidth() / photo.getHeight();
        Size best = null;
        for (Size size : sizes) {
            final double difference = (double) size.getWidth() / size.getHeight() - shape;
            if (size.getHeight() >= MIN_HEIGHT && Math.abs(difference) < 0.05
                    && (best == null || area(size) < area(best))) {
                best = size;
            }
        }
        return best != null ? best : new Size(640, 480);
    }

    private static long area(Size size) {
        return (long) size.getWidth() * size.getHeight();
    }
}
