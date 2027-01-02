#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Tecno's camera app from stock, without the modes that need more of the stock
# system. Only used after extract-blobs.py --camera, see README.md.

PRODUCT_PACKAGES += \
    LK7Camera \
    LK7CameraName \
    privapp-permissions-lk7-camera.xml

$(call inherit-product, vendor/tecno/LK7/camera/camera-vendor.mk)
