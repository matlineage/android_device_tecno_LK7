#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# VoLTE and VoWiFi with MediaTek's IMS apps from stock system_ext. Not used
# with LK7_WITH_IMS=false, see README.md.

ifeq ($(wildcard vendor/tecno/LK7/ims/ims-vendor.mk),)
$(error The stock IMS files are missing, run extract-blobs.py without --no-ims or build with LK7_WITH_IMS=false)
endif

# Classes the apps expect from MediaTek's framework
$(call inherit-product, hardware/lineage/compat/frameworks/compat.mk)
$(call inherit-product, hardware/mediatek/frameworks/mediatek-frameworks.mk)

# The overlays in hardware/mediatek go to vendor, which is prebuilt here
PRODUCT_PACKAGES += \
    LK7ImsCarrierConfigRes \
    LK7ImsFrameworksRes \
    LK7ImsTelephonyRes \
    com.mediatek.ims.oemplugin \
    com.mediatek.ims.oemplugin.xml \
    com.mediatek.ims.config.xml \
    privapp-permissions-lk7-ims.xml

# No video calls: they need vtservice and its libraries, and the IMS app
# crashes without them if this is on
PRODUCT_PRODUCT_PROPERTIES += \
    persist.vendor.vilte_support=0 \
    persist.vendor.viwifi_support=0

$(call inherit-product, vendor/tecno/LK7/ims/ims-vendor.mk)
