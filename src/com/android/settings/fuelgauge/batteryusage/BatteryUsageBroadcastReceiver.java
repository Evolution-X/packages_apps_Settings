/*
 * Copyright (C) 2022 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.settings.fuelgauge.batteryusage;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.android.settings.fuelgauge.BatteryUtils;
import com.android.settings.overlay.FeatureFactory;
import com.android.settingslib.fuelgauge.BatteryStatus;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** A {@link BatteryUsageBroadcastReceiver} for battery usage data requesting. */
public final class BatteryUsageBroadcastReceiver extends BroadcastReceiver {
    private static final String TAG = "BatteryUsageBroadcastReceiver";

    /** An intent action to request Settings to clear cache data. */
    public static final String ACTION_CLEAR_BATTERY_CACHE_DATA =
            "com.android.settings.battery.action.CLEAR_BATTERY_CACHE_DATA";

    /** An intent action for power is plugging. */
    public static final String ACTION_BATTERY_PLUGGING =
            "com.android.settings.battery.action.ACTION_BATTERY_PLUGGING";

    /** An intent action for power is unplugging. */
    public static final String ACTION_BATTERY_UNPLUGGING =
            "com.android.settings.battery.action.ACTION_BATTERY_UNPLUGGING";

    @VisibleForTesting static long sBroadcastDelayFromBoot = Duration.ofMinutes(40).toMillis();
    @VisibleForTesting static boolean sIsDebugMode = Build.TYPE.equals("userdebug");

    @VisibleForTesting boolean mFetchBatteryUsageData = false;

    private static final ExecutorService sExecutor = Executors.newSingleThreadExecutor();

    @VisibleForTesting ExecutorService mExecutor = sExecutor;

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        final String action = intent.getAction();
        Log.d(TAG, "onReceive:" + action);
        if (com.android.settingslib.fuelgauge.BatteryUtils.isAdditionalProfile(context)) {
            Log.w(TAG, "do nothing for an additional profile action=" + action);
            return;
        }
        mExecutor.execute(() -> DatabaseUtils.recordDateTime(context, action));
        final String fullChargeIntentAction =
                FeatureFactory.getFeatureFactory()
                        .getPowerUsageFeatureProvider()
                        .getFullChargeIntentAction();
        switch (action) {
            case Intent.ACTION_BATTERY_LEVEL_CHANGED:
                // Only when fullChargeIntentAction is ACTION_BATTERY_LEVEL_CHANGED,
                // ACTION_BATTERY_LEVEL_CHANGED will be considered as the full charge event and then
                // start usage events fetching.
                if (Intent.ACTION_BATTERY_LEVEL_CHANGED.equals(fullChargeIntentAction)) {
                    Log.d(TAG, "fetch data because of event: ACTION_BATTERY_LEVEL_CHANGED");
                    if (shouldFetchUsageData(context, intent)) {
                        final PendingResult pendingResult = goAsync();
                        fetchUsageData(context, () -> finishPendingResult(pendingResult));
                    }
                }
                break;
            case ACTION_BATTERY_PLUGGING: {
                final PendingResult pendingResult = goAsync();
                sendBatteryEventData(
                        context,
                        BatteryEventType.POWER_CONNECTED,
                        () -> finishPendingResult(pendingResult));
                break;
            }
            case ACTION_BATTERY_UNPLUGGING: {
                // Only when fullChargeIntentAction is ACTION_POWER_DISCONNECTED,
                // ACTION_BATTERY_UNPLUGGING will be considered as the full charge event and then
                // start usage events fetching.
                final boolean shouldFetch =
                        Intent.ACTION_POWER_DISCONNECTED.equals(fullChargeIntentAction)
                                && shouldFetchUsageData(context, intent);
                final PendingResult pendingResult = goAsync();
                final AtomicInteger pendingTasks = new AtomicInteger(shouldFetch ? 2 : 1);
                final Runnable onTaskComplete =
                        () -> {
                            if (pendingTasks.decrementAndGet() == 0) {
                                finishPendingResult(pendingResult);
                            }
                        };
                sendBatteryEventData(context, BatteryEventType.POWER_DISCONNECTED, onTaskComplete);
                if (shouldFetch) {
                    Log.d(TAG, "fetch data because of event: ACTION_POWER_DISCONNECTED");
                    fetchUsageData(context, onTaskComplete);
                }
                break;
            }
            case ACTION_CLEAR_BATTERY_CACHE_DATA:
                if (sIsDebugMode) {
                    BatteryDiffEntry.clearCache();
                    BatteryEntry.clearUidCache();
                }
                break;
        }
    }

    private boolean shouldFetchUsageData(Context context, Intent intent) {
        final Intent batteryIntent = BatteryUtils.getBatteryIntent(context);
        if (batteryIntent == null) {
            Log.w(TAG, "tryToFetchUsageData: ignore from null battery intent");
            return false;
        }
        // Returns when battery is not fully charged.
        if (!isChargedFromIntent(intent, batteryIntent)) {
            return false;
        }

        final boolean delayHourlyJobWhenBooting =
                FeatureFactory.getFeatureFactory()
                        .getPowerUsageFeatureProvider()
                        .delayHourlyJobWhenBooting();
        final long broadcastDelay = sBroadcastDelayFromBoot - SystemClock.elapsedRealtime();
        // If current boot time is smaller than expected delay, cancel sending the broadcast.
        if (delayHourlyJobWhenBooting && broadcastDelay > 0) {
            Log.d(
                    TAG,
                    "cancel sendBroadcastToFetchUsageData when broadcastDelay is "
                            + broadcastDelay
                            + "ms.");
            return false;
        }

        return true;
    }

    private boolean isChargedFromIntent(Intent intent, Intent batteryIntent) {
        if (BatteryStatus.isCharged(batteryIntent)) {
            return true;
        }
        if (intent == null || !Intent.ACTION_BATTERY_LEVEL_CHANGED.equals(intent.getAction())) {
            return false;
        }
        final ArrayList<Bundle> events =
                intent.getParcelableArrayListExtra(BatteryManager.EXTRA_EVENTS, Bundle.class);
        if (events == null) {
            return false;
        }
        for (Bundle event : events) {
            if (event == null) {
                continue;
            }
            final int status =
                    event.getInt(
                            BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            final int level = event.getInt(BatteryManager.EXTRA_LEVEL, -1);
            final int scale = event.getInt(BatteryManager.EXTRA_SCALE, 0);
            final int percentage =
                    scale > 0 ? Math.round((level / (float) scale) * 100f) : level;
            if (BatteryStatus.isCharged(status, percentage)) {
                return true;
            }
        }
        return false;
    }

    private void fetchUsageData(Context context, @Nullable Runnable onComplete) {
        mFetchBatteryUsageData = true;
        BatteryUsageDataLoader.enqueueWork(context, /* isFullChargeStart= */ true, onComplete);
        BootBroadcastReceiver.invokeJobRecheck(context);
    }

    private void sendBatteryEventData(
            Context context, BatteryEventType batteryEventType, @Nullable Runnable onComplete) {
        final long timestamp = System.currentTimeMillis();
        final Intent intent = BatteryUtils.getBatteryIntent(context);
        final int batteryLevel = BatteryStatus.getBatteryLevel(intent);
        mExecutor.execute(
                () -> {
                    try {
                        DatabaseUtils.sendBatteryEventData(
                                context,
                                ConvertUtils.convertToBatteryEvent(
                                        timestamp, batteryEventType, batteryLevel));
                    } finally {
                        if (onComplete != null) {
                            onComplete.run();
                        }
                    }
                });
    }

    private static void finishPendingResult(@Nullable PendingResult pendingResult) {
        if (pendingResult != null) {
            pendingResult.finish();
        }
    }
}
