/*
 * Copyright (C) 2008 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 */

// Modified for Hacker's Keyboard v2; see the repository history for details.
package com.baodeep.hackerskeyboard;

import java.util.HashMap;
import java.util.Map;

import android.Manifest;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.backup.BackupManager;
import android.content.DialogInterface;
import android.content.ActivityNotFoundException;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Build;
import android.text.AutoText;
import android.text.InputType;
import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceGroup;

public class LatinIMESettings extends FragmentActivity
        implements DialogInterface.OnDismissListener {

    static final String FRAGMENT_TAG = "main_preferences";

    private static final String QUICK_FIXES_KEY = "quick_fixes";
    private static final String PREDICTION_SETTINGS_KEY = "prediction_settings";
    private static final String VOICE_SETTINGS_KEY = "voice_mode";
    /* package */ static final String PREF_SETTINGS_KEY = "settings_key";
    static final String INPUT_CONNECTION_INFO = "input_connection_info";    

    private static final String TAG = "LatinIMESettings";

    // Dialog ids
    private static final int VOICE_INPUT_CONFIRM_DIALOG = 0;

    private boolean mOkClicked = false;

    @Override
    protected void onCreate(Bundle icicle) {
        super.onCreate(icicle);
        ActivityInsets.apply(this);
        if (icicle == null) {
            getSupportFragmentManager()
                    .beginTransaction()
                    .replace(android.R.id.content, new MainPreferenceFragment(), FRAGMENT_TAG)
                    .commitNow();
        }
    }

    static Map<Integer, String> INPUT_CLASSES = new HashMap<Integer, String>();
    static Map<Integer, String> DATETIME_VARIATIONS = new HashMap<Integer, String>();
    static Map<Integer, String> TEXT_VARIATIONS = new HashMap<Integer, String>();
    static Map<Integer, String> NUMBER_VARIATIONS = new HashMap<Integer, String>();
    static {
        INPUT_CLASSES.put(0x00000004, "DATETIME");
        INPUT_CLASSES.put(0x00000002, "NUMBER");
        INPUT_CLASSES.put(0x00000003, "PHONE");
        INPUT_CLASSES.put(0x00000001, "TEXT"); 
        INPUT_CLASSES.put(0x00000000, "NULL");
        
        DATETIME_VARIATIONS.put(0x00000010, "DATE");
        DATETIME_VARIATIONS.put(0x00000020, "TIME");

        NUMBER_VARIATIONS.put(0x00000010, "PASSWORD");

        TEXT_VARIATIONS.put(0x00000020, "EMAIL_ADDRESS");
        TEXT_VARIATIONS.put(0x00000030, "EMAIL_SUBJECT");
        TEXT_VARIATIONS.put(0x000000b0, "FILTER");
        TEXT_VARIATIONS.put(0x00000050, "LONG_MESSAGE");
        TEXT_VARIATIONS.put(0x00000080, "PASSWORD");
        TEXT_VARIATIONS.put(0x00000060, "PERSON_NAME");
        TEXT_VARIATIONS.put(0x000000c0, "PHONETIC");
        TEXT_VARIATIONS.put(0x00000070, "POSTAL_ADDRESS");
        TEXT_VARIATIONS.put(0x00000040, "SHORT_MESSAGE");
        TEXT_VARIATIONS.put(0x00000010, "URI");
        TEXT_VARIATIONS.put(0x00000090, "VISIBLE_PASSWORD");
        TEXT_VARIATIONS.put(0x000000a0, "WEB_EDIT_TEXT");
        TEXT_VARIATIONS.put(0x000000d0, "WEB_EMAIL_ADDRESS");
        TEXT_VARIATIONS.put(0x000000e0, "WEB_PASSWORD");

    }
    
    private static void addBit(StringBuffer buf, int bit, String str) {
        if (bit != 0) {
            buf.append("|");
            buf.append(str);
        }
    }

    private static String inputTypeDesc(int type) {
        int cls = type & 0x0000000f; // MASK_CLASS
        int flags = type & 0x00fff000; // MASK_FLAGS
        int var = type &  0x00000ff0; // MASK_VARIATION

        StringBuffer out = new StringBuffer();
        String clsName = INPUT_CLASSES.get(cls);
        out.append(clsName != null ? clsName : "?");
        
        if (cls == InputType.TYPE_CLASS_TEXT) {
            String varName = TEXT_VARIATIONS.get(var);
            if (varName != null) {
                out.append(".");
                out.append(varName);
            }
            addBit(out, flags & 0x00010000, "AUTO_COMPLETE");
            addBit(out, flags & 0x00008000, "AUTO_CORRECT");
            addBit(out, flags & 0x00001000, "CAP_CHARACTERS");
            addBit(out, flags & 0x00004000, "CAP_SENTENCES");
            addBit(out, flags & 0x00002000, "CAP_WORDS");
            addBit(out, flags & 0x00040000, "IME_MULTI_LINE");
            addBit(out, flags & 0x00020000, "MULTI_LINE");
            addBit(out, flags & 0x00080000, "NO_SUGGESTIONS");
        } else if (cls == InputType.TYPE_CLASS_NUMBER) {
            String varName = NUMBER_VARIATIONS.get(var);
            if (varName != null) {
                out.append(".");
                out.append(varName);
            }
            addBit(out, flags & 0x00002000, "DECIMAL");
            addBit(out, flags & 0x00001000, "SIGNED");        
        } else if (cls == InputType.TYPE_CLASS_DATETIME) {
            String varName = DATETIME_VARIATIONS.get(var);
            if (varName != null) {
                out.append(".");
                out.append(varName);
            }
        }
        return out.toString();
    }

    private void showVoiceConfirmation() {
        mOkClicked = false;
        showDialog(VOICE_INPUT_CONFIRM_DIALOG);
    }

    @Override
    protected Dialog onCreateDialog(int id) {
        switch (id) {
            default:
                Log.e(TAG, "unknown dialog " + id);
                return null;
        }
    }

    public void onDismiss(DialogInterface dialog) {
        if (!mOkClicked) {
            // This assumes that onPreferenceClick gets called first, and this if the user
            // agreed after the warning, we set the mOkClicked value to true.
            Fragment fragment = getSupportFragmentManager().findFragmentByTag(FRAGMENT_TAG);
            if (fragment instanceof MainPreferenceFragment) {
                ((MainPreferenceFragment) fragment).disableVoiceMode();
            }
        }
    }

    public static class MainPreferenceFragment extends SeekBarPreferenceFragmentCompat
            implements SharedPreferences.OnSharedPreferenceChangeListener {
        private CheckBoxPreference mQuickFixes;
        private ListPreference mVoicePreference;
        private ListPreference mSettingsKeyPreference;
        private ListPreference mKeyboardModePortraitPreference;
        private ListPreference mKeyboardModeLandscapePreference;
        private Preference mInputConnectionInfo;
        private Preference mLabelVersion;
        private SharedPreferences mPreferences;
        private BackupManager mBackupManager;
        private boolean mPreferenceListenerActive;
        private boolean mVoiceOn;
        private String mVoiceModeOff;
        private CheckBoxPreference mNotificationPreference;
        private Preference mNotificationAccess;
        private final ActivityResultLauncher<String> mNotificationPermission =
                registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                        granted -> refreshNotificationState());

        @Override
        public void onCreatePreferences(Bundle savedInstanceState, String rootKey) {
            mBackupManager = createBackupManager();
            setPreferencesFromResource(R.xml.prefs, rootKey);
            mQuickFixes = findPreference(QUICK_FIXES_KEY);
            mVoicePreference = findPreference(VOICE_SETTINGS_KEY);
            mSettingsKeyPreference = findPreference(PREF_SETTINGS_KEY);
            mInputConnectionInfo = findPreference(INPUT_CONNECTION_INFO);
            mLabelVersion = findPreference("label_version");

            // TODO(klausw): remove these when no longer needed
            mKeyboardModePortraitPreference = findPreference("pref_keyboard_mode_portrait");
            mKeyboardModeLandscapePreference = findPreference("pref_keyboard_mode_landscape");

            EditTextPreference suggestedPunctuation =
                    findPreference("pref_suggested_punctuation");
            suggestedPunctuation.setSummaryProvider(
                    new Preference.SummaryProvider<EditTextPreference>() {
                        @Override
                        public CharSequence provideSummary(EditTextPreference preference) {
                            return preference.getText();
                        }
                    });

            mPreferences = getPreferenceManager().getSharedPreferences();
            mNotificationPreference = findPreference(LatinIME.PREF_KEYBOARD_NOTIFICATION);
            // This is an action, not a new persisted preference or migration key.
            mNotificationAccess = new Preference(requireContext());
            mNotificationAccess.setPersistent(false);
            mNotificationAccess.setTitle(R.string.notification_access_title);
            mNotificationAccess.setSummary(R.string.notification_access_explanation);
            mNotificationAccess.setOrder(mNotificationPreference.getOrder() + 1);
            mNotificationAccess.setOnPreferenceClickListener(preference -> {
                openNotificationSettings();
                return true;
            });
            mNotificationPreference.getParent().addPreference(mNotificationAccess);
            mNotificationPreference.setOnPreferenceChangeListener((preference, value) -> {
                if (Boolean.TRUE.equals(value)) {
                    switch (NotificationAccess.onEnable(requireContext())) {
                        case REQUEST_PERMISSION:
                            if (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) {
                                if (getChildFragmentManager().findFragmentByTag("notification_rationale") == null) {
                                    new NotificationRationaleFragment().show(
                                            getChildFragmentManager(), "notification_rationale");
                                }
                            } else {
                                requestNotificationPermission();
                            }
                            break;
                        case OPEN_SETTINGS:
                            openNotificationSettings();
                            break;
                        default:
                            break;
                    }
                }
                return true; // Persist desired state even if Android denies permission.
            });
            mVoiceModeOff = getString(R.string.voice_mode_off);
            mVoiceOn = !mPreferences.getString(VOICE_SETTINGS_KEY, mVoiceModeOff)
                    .equals(mVoiceModeOff);
        }

        BackupManager createBackupManager() {
            return new BackupManager(requireContext().getApplicationContext());
        }

        @Override
        public void onStart() {
            super.onStart();
            mPreferenceListenerActive = true;
            mPreferences.registerOnSharedPreferenceChangeListener(this);
        }

        @Override
        public void onStop() {
            mPreferenceListenerActive = false;
            mPreferences.unregisterOnSharedPreferenceChangeListener(this);
            super.onStop();
        }

        @Override
        public void onResume() {
            super.onResume();
            int autoTextSize = AutoText.getSize(getListView());
            if (autoTextSize < 1) {
                PreferenceGroup predictionSettings = findPreference(PREDICTION_SETTINGS_KEY);
                predictionSettings.removePreference(mQuickFixes);
            }

            Log.i(TAG, "compactModeEnabled="
                    + LatinIME.sKeyboardSettings.compactModeEnabled);
            if (!LatinIME.sKeyboardSettings.compactModeEnabled) {
                CharSequence[] oldEntries = mKeyboardModePortraitPreference.getEntries();
                CharSequence[] oldValues = mKeyboardModePortraitPreference.getEntryValues();

                if (oldEntries.length > 2) {
                    CharSequence[] newEntries =
                            new CharSequence[] { oldEntries[0], oldEntries[2] };
                    CharSequence[] newValues =
                            new CharSequence[] { oldValues[0], oldValues[2] };
                    mKeyboardModePortraitPreference.setEntries(newEntries);
                    mKeyboardModePortraitPreference.setEntryValues(newValues);
                    mKeyboardModeLandscapePreference.setEntries(newEntries);
                    mKeyboardModeLandscapePreference.setEntryValues(newValues);
                }
            }

            updateSummaries();
            updateVersionSummary();
            refreshNotificationState();
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences prefs, String key) {
            // Persisted writes still need backup when delivery outlives the UI.
            mBackupManager.dataChanged();
            // Unregister cannot revoke a listener snapshot already queued on main.
            if (!mPreferenceListenerActive) return;
            // If turning on voice input, show dialog
            if (key.equals(VOICE_SETTINGS_KEY) && !mVoiceOn) {
                if (!prefs.getString(VOICE_SETTINGS_KEY, mVoiceModeOff)
                        .equals(mVoiceModeOff)) {
                    ((LatinIMESettings) requireActivity()).showVoiceConfirmation();
                }
            }
            mVoiceOn = !prefs.getString(VOICE_SETTINGS_KEY, mVoiceModeOff)
                    .equals(mVoiceModeOff);
            updateVoiceModeSummary();
            updateSummaries();
            if (LatinIME.PREF_KEYBOARD_NOTIFICATION.equals(key)) refreshNotificationState();
        }

        private void requestNotificationPermission() {
            if (Build.VERSION.SDK_INT >= 33 && requireContext().getApplicationInfo().targetSdkVersion >= 33) {
                mNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }

        private void openNotificationSettings() {
            try {
                startActivity(NotificationAccess.settingsIntent(requireContext()));
            } catch (ActivityNotFoundException unavailable) {
                try {
                    startActivity(NotificationAccess.appDetailsIntent(requireContext()));
                } catch (ActivityNotFoundException noSettings) {
                    Toast.makeText(requireContext(), R.string.notification_settings_unavailable,
                            Toast.LENGTH_LONG).show();
                }
            }
        }

        private void refreshNotificationState() {
            if (!isAdded() || mNotificationPreference == null) return;
            boolean blocked = mPreferences.getBoolean(LatinIME.PREF_KEYBOARD_NOTIFICATION,
                    getResources().getBoolean(R.bool.default_keyboard_notification))
                    && !NotificationAccess.canPost(requireContext());
            mNotificationPreference.setSummaryOn(blocked
                    ? R.string.notification_blocked : R.string.summary_keyboard_notification_true);
            mNotificationAccess.setVisible(blocked);
            NotificationActions.refresh(requireContext());
        }

        private void updateSummaries() {
            Resources res = getResources();
            mSettingsKeyPreference.setSummary(
                    res.getStringArray(R.array.settings_key_modes)
                    [mSettingsKeyPreference.findIndexOfValue(
                            mSettingsKeyPreference.getValue())]);

            mInputConnectionInfo.setSummary(String.format("%s type=%s",
                    LatinIME.sKeyboardSettings.editorPackageName,
                    inputTypeDesc(LatinIME.sKeyboardSettings.editorInputType)));
        }

        private void updateVoiceModeSummary() {
            mVoicePreference.setSummary(
                    getResources().getStringArray(R.array.voice_input_modes_summary)
                    [mVoicePreference.findIndexOfValue(mVoicePreference.getValue())]);
        }

        private void updateVersionSummary() {
            String version = "";
            try {
                PackageInfo info = requireContext().getPackageManager().getPackageInfo(
                        requireContext().getPackageName(), PackageManager.GET_SIGNATURES);
                version = info.versionName;
                boolean isOfficial = false;
                for (Signature sig : info.signatures) {
                    byte[] b = sig.toByteArray();
                    int out = 0;
                    for (int i = 0; i < b.length; ++i) {
                        int pos = i % 4;
                        out ^= b[i] << (pos * 4);
                    }
                    if (out == -466825) {
                        isOfficial = true;
                    }
                    //version += " [" + Integer.toHexString(out) + "]";
                }
                version += isOfficial ? " official" : " custom";
            } catch (PackageManager.NameNotFoundException e) {
                Log.e(TAG, "Could not find version info.");
            }

            mLabelVersion.setSummary(version);
        }

        private void disableVoiceMode() {
            mVoicePreference.setValue(mVoiceModeOff);
        }
    }

    public static class NotificationRationaleFragment extends DialogFragment {
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            return new AlertDialog.Builder(requireContext())
                    .setTitle(R.string.notification_access_title)
                    .setMessage(R.string.notification_access_explanation)
                    .setPositiveButton(R.string.notification_permission_allow, (dialog, which) ->
                            ((MainPreferenceFragment) requireParentFragment()).requestNotificationPermission())
                    .setNeutralButton(R.string.notification_system_settings, (dialog, which) ->
                            ((MainPreferenceFragment) requireParentFragment()).openNotificationSettings())
                    .setNegativeButton(android.R.string.cancel, null)
                    .create();
        }
    }
}
