#
# SPDX-FileCopyrightText: The LineageOS Project
# SPDX-License-Identifier: Apache-2.0
#

# Inherit from those products. Most specific first.
$(call inherit-product, $(SRC_TARGET_DIR)/product/core_64_bit_only.mk)
$(call inherit-product, $(SRC_TARGET_DIR)/product/full_base_telephony.mk)

# Inherit from LK7 device
$(call inherit-product, device/tecno/LK7/device.mk)

# Inherit some common Lineage stuff.
$(call inherit-product, vendor/lineage/config/common_full_phone.mk)

PRODUCT_NAME := lineage_LK7
PRODUCT_DEVICE := LK7
PRODUCT_BRAND := TECNO
PRODUCT_MANUFACTURER := TECNO
PRODUCT_MODEL := TECNO LK7

PRODUCT_BUILD_PROP_OVERRIDES += \
    BuildDesc="LK7-OP-user 16 BP2A.250605.031.A3 301650037 release-keys" \
    BuildFingerprint=TECNO/LK7-OP/TECNO-LK7:16/BP2A.250605.031.A3/301650037:user/release-keys \
    DeviceName=TECNO-LK7 \
    DeviceProduct=LK7-OP
