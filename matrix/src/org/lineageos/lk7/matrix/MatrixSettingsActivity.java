/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.lk7.matrix;

import android.os.Bundle;

import androidx.preference.PreferenceFragmentCompat;

import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity;

public class MatrixSettingsActivity extends CollapsingToolbarBaseActivity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null) {
            getSupportFragmentManager().beginTransaction()
                    .replace(com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                            new SettingsFragment())
                    .commit();
        }
    }

    public static class SettingsFragment extends PreferenceFragmentCompat {
        private final Matrix mMatrix = new Matrix();

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            setPreferencesFromResource(R.xml.matrix_settings, rootKey);

            findPreference(Prefs.ENABLE).setOnPreferenceChangeListener((preference, value) -> {
                // Run after the new value is stored
                getListView().post(() -> MatrixService.update(preference.getContext()));
                return true;
            });
            findPreference(Prefs.TEST).setOnPreferenceClickListener(preference -> {
                mMatrix.play(Matrix.EFFECT_NOTIFICATION, Prefs.brightness(preference.getContext()));
                return true;
            });
        }

        @Override
        public void onDestroy() {
            mMatrix.close();
            super.onDestroy();
        }
    }
}
