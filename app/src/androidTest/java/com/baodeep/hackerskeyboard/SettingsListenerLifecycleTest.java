// SPDX-License-Identifier: Apache-2.0
package com.baodeep.hackerskeyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Instrumentation;
import android.app.backup.BackupManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import androidx.lifecycle.Lifecycle;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Real queued SharedPreferences notifications; only a synthetic boolean is stored. */
@RunWith(AndroidJUnit4.class)
public class SettingsListenerLifecycleTest {
    private static final String KEY = "test_queued_settings_listener";
    private static final String MARKER = "synthetic unchanged summary";

    @Test
    public void queuedChangesAreIgnoredWhileStoppedAndDetachedButHandledAfterRestart() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(
                instrumentation.getTargetContext());
        assertFalse("Disposable fixture key must not exist", prefs.contains(KEY));
        LatinIMESettings activity = (LatinIMESettings) instrumentation.startActivitySync(
                new Intent(instrumentation.getTargetContext(), LatinIMESettings.class)
                        .setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.waitForIdleSync();
        LatinIMESettings.MainPreferenceFragment[] fragment =
                new LatinIMESettings.MainPreferenceFragment[1];
        Preference[] summary = new Preference[1];
        try {
            instrumentation.runOnMainSync(() -> {
                fragment[0] = (LatinIMESettings.MainPreferenceFragment) activity
                        .getSupportFragmentManager().findFragmentByTag(LatinIMESettings.FRAGMENT_TAG);
                assertNotNull(fragment[0]);
                summary[0] = fragment[0].findPreference(LatinIMESettings.PREF_SETTINGS_KEY);
                assertNotNull(summary[0]);
                summary[0].setSummary(MARKER);
                // The worker captures the registered listener and posts delivery to main.
                // Main stays blocked until the write returns, then stops the fragment
                // before it can process the queued callback.
                queueChangeWhileMainIsBlocked(prefs, true);
                activity.getSupportFragmentManager().beginTransaction()
                        .setMaxLifecycle(fragment[0], Lifecycle.State.CREATED).commitNow();
                assertTrue(fragment[0].isAdded());
                assertEquals(Lifecycle.State.CREATED, fragment[0].getLifecycle().getCurrentState());
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertEquals(MARKER, summary[0].getSummary().toString());
                activity.getSupportFragmentManager().beginTransaction()
                        .setMaxLifecycle(fragment[0], Lifecycle.State.RESUMED).commitNow();
                summary[0].setSummary(MARKER);
                queueChangeWhileMainIsBlocked(prefs, false);
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertFalse("Started listener must still refresh summaries",
                        MARKER.contentEquals(summary[0].getSummary()));
                summary[0].setSummary(MARKER);
                queueChangeWhileMainIsBlocked(prefs, true);
                activity.getSupportFragmentManager().beginTransaction()
                        .remove(fragment[0]).commitNow();
                assertFalse(fragment[0].isAdded());
            });
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() ->
                    assertEquals(MARKER, summary[0].getSummary().toString()));
        } finally {
            instrumentation.runOnMainSync(activity::finish);
            instrumentation.waitForIdleSync();
            assertTrue(prefs.edit().remove(KEY).commit());
            instrumentation.waitForIdleSync();
        }
    }

    @Test
    public void queuedChangesDoNotAccessDetachedSecondarySettingsFragments() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(
                instrumentation.getTargetContext());
        assertFalse("Disposable fixture key must not exist", prefs.contains(KEY));
        Class<?>[] screens = {PrefScreenActions.class, PrefScreenFeedback.class, PrefScreenView.class};
        try {
            for (Class<?> screen : screens) {
                FragmentActivity activity = (FragmentActivity) instrumentation.startActivitySync(
                        new Intent(instrumentation.getTargetContext(), screen)
                                .setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                instrumentation.waitForIdleSync();
                try {
                    instrumentation.runOnMainSync(() -> {
                        Fragment fragment = activity.getSupportFragmentManager().getFragments().get(0);
                        assertTrue(fragment.getLifecycle().getCurrentState()
                                .isAtLeast(Lifecycle.State.STARTED));
                        queueChangeWhileMainIsBlocked(prefs, true);
                        activity.getSupportFragmentManager().beginTransaction()
                                .setMaxLifecycle(fragment, Lifecycle.State.CREATED).commitNow();
                        assertTrue(fragment.isAdded());
                        activity.getSupportFragmentManager().beginTransaction()
                                .remove(fragment).commitNow();
                        assertFalse(fragment.isAdded());
                    });
                    instrumentation.waitForIdleSync();
                } finally {
                    instrumentation.runOnMainSync(activity::finish);
                    instrumentation.waitForIdleSync();
                    assertTrue(prefs.edit().remove(KEY).commit());
                    instrumentation.waitForIdleSync();
                }
            }
        } finally {
            assertTrue(prefs.edit().remove(KEY).commit());
            instrumentation.waitForIdleSync();
        }
    }

    private static final class RecordingBackupManager extends BackupManager {
        int notifications;
        RecordingBackupManager(Context context) { super(context); }
        @Override public void dataChanged() { notifications++; }
    }

    public static class RecordingMainFragment extends LatinIMESettings.MainPreferenceFragment {
        RecordingBackupManager backup;
        @Override BackupManager createBackupManager() {
            backup = new RecordingBackupManager(requireContext().getApplicationContext());
            return backup;
        }
    }

    public static class RecordingActionsFragment extends PrefScreenActions.ActionsPreferenceFragment {
        RecordingBackupManager backup;
        @Override BackupManager createBackupManager() {
            backup = new RecordingBackupManager(requireContext().getApplicationContext());
            return backup;
        }
    }

    public static class RecordingFeedbackFragment extends PrefScreenFeedback.FeedbackPreferenceFragment {
        RecordingBackupManager backup;
        @Override BackupManager createBackupManager() {
            backup = new RecordingBackupManager(requireContext().getApplicationContext());
            return backup;
        }
    }

    public static class RecordingViewFragment extends PrefScreenView.ViewPreferenceFragment {
        RecordingBackupManager backup;
        @Override BackupManager createBackupManager() {
            backup = new RecordingBackupManager(requireContext().getApplicationContext());
            return backup;
        }
    }

    @Test
    public void queuedPersistedChangesStillRequestBackupWhileStoppedAndDetached() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(
                instrumentation.getTargetContext());
        assertFalse("Disposable fixture key must not exist", prefs.contains(KEY));
        Fragment[] fragments = {new RecordingMainFragment(), new RecordingActionsFragment(),
                new RecordingFeedbackFragment(), new RecordingViewFragment()};
        Class<?>[] screens = {LatinIMESettings.class, PrefScreenActions.class,
                PrefScreenFeedback.class, PrefScreenView.class};
        for (int index = 0; index < fragments.length; index++) {
            Fragment fragment = fragments[index];
            FragmentActivity activity = (FragmentActivity) instrumentation.startActivitySync(
                    new Intent(instrumentation.getTargetContext(), screens[index])
                            .setAction(Intent.ACTION_MAIN).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            instrumentation.waitForIdleSync();
            RecordingBackupManager[] backup = new RecordingBackupManager[1];
            Preference[] summary = new Preference[1];
            try {
                instrumentation.runOnMainSync(() -> {
                    activity.getSupportFragmentManager().beginTransaction()
                            .replace(android.R.id.content, fragment).commitNow();
                    if (fragment instanceof RecordingMainFragment) {
                        backup[0] = ((RecordingMainFragment) fragment).backup;
                        summary[0] = ((RecordingMainFragment) fragment)
                                .findPreference(LatinIMESettings.PREF_SETTINGS_KEY);
                    } else if (fragment instanceof RecordingActionsFragment) {
                        backup[0] = ((RecordingActionsFragment) fragment).backup;
                    } else if (fragment instanceof RecordingFeedbackFragment) {
                        backup[0] = ((RecordingFeedbackFragment) fragment).backup;
                    } else {
                        backup[0] = ((RecordingViewFragment) fragment).backup;
                    }
                    assertNotNull(backup[0]);
                    queueChangeWhileMainIsBlocked(prefs, true);
                });
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> {
                    assertEquals("Active edit requests backup", 1, backup[0].notifications);
                    if (summary[0] != null) summary[0].setSummary(MARKER);
                    queueChangeWhileMainIsBlocked(prefs, false);
                    activity.getSupportFragmentManager().beginTransaction()
                            .setMaxLifecycle(fragment, Lifecycle.State.CREATED).commitNow();
                    assertTrue(fragment.isAdded());
                });
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> {
                    assertEquals("Persisted edit delivered after stop still requests backup",
                            2, backup[0].notifications);
                    if (summary[0] != null) assertEquals(MARKER, summary[0].getSummary().toString());
                    activity.getSupportFragmentManager().beginTransaction()
                            .setMaxLifecycle(fragment, Lifecycle.State.RESUMED).commitNow();
                    queueChangeWhileMainIsBlocked(prefs, true);
                });
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> {
                    assertEquals("Restarted edit requests backup", 3, backup[0].notifications);
                    if (summary[0] != null) summary[0].setSummary(MARKER);
                    queueChangeWhileMainIsBlocked(prefs, false);
                    activity.getSupportFragmentManager().beginTransaction().remove(fragment).commitNow();
                    assertFalse(fragment.isAdded());
                });
                instrumentation.waitForIdleSync();
                instrumentation.runOnMainSync(() -> {
                    assertEquals("Persisted edit delivered after detach still requests backup",
                            4, backup[0].notifications);
                    if (summary[0] != null) assertEquals(MARKER, summary[0].getSummary().toString());
                });
            } finally {
                instrumentation.runOnMainSync(activity::finish);
                instrumentation.waitForIdleSync();
                assertTrue(prefs.edit().remove(KEY).commit());
                instrumentation.waitForIdleSync();
            }
        }
    }

    private static void queueChangeWhileMainIsBlocked(SharedPreferences prefs, boolean value) {
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        new Thread(() -> {
            try {
                assertTrue(prefs.edit().putBoolean(KEY, value).commit());
            } catch (Throwable error) {
                failure.set(error);
            } finally {
                completed.countDown();
            }
        }, "synthetic-settings-writer").start();
        try {
            assertTrue("Preference worker did not finish", completed.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
        if (failure.get() != null) throw new AssertionError(failure.get());
    }
}
