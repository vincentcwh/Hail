package com.aistra.hail.work

import android.content.Context
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.aistra.hail.app.CloneUserManager
import com.aistra.hail.app.HailData
import com.aistra.hail.utils.HSystem

/**
 * Watches the last resumed package using UsageStats events.
 * It only operates on the selected non-owner clone user.
 */
class AutoFreezeOnExitWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val packageName = inputData.getString(HailData.KEY_PACKAGE) ?: return Result.failure()
        val userId = inputData.getInt(KEY_USER_ID, -1)
        val launchTime = inputData.getLong(KEY_LAUNCH_TIME, 0L)
        if (!HailData.autoFreezeOnExit) return Result.success()
        if (userId <= 0 || launchTime <= 0L || CloneUserManager.userId != userId) return Result.success()
        if (!HSystem.checkOpUsageStats(applicationContext)) return Result.success()

        val now = System.currentTimeMillis()
        val latest = HSystem.latestForegroundEvent(applicationContext, launchTime - 2_000L, now)
            ?: return reschedule(packageName, userId, launchTime, CHECK_INTERVAL_SECONDS)

        // The clone is still in the foreground. Keep a lightweight, delayed WorkManager check.
        if (latest.first == packageName) {
            return reschedule(packageName, userId, launchTime, CHECK_INTERVAL_SECONDS)
        }

        // The latest resumed app is no longer the clone. Count the requested 10 seconds
        // from that foreground transition, not from the original launch time.
        val remainingMillis = FREEZE_DELAY_MILLIS - (now - latest.second)
        if (remainingMillis > 0L) {
            return reschedule(packageName, userId, launchTime, (remainingMillis + 999L) / 1_000L)
        }

        if (!CloneUserManager.isAppFrozen(packageName)) {
            CloneUserManager.setAppFrozen(packageName, true)
        }
        return Result.success()
    }

    private fun reschedule(packageName: String, userId: Int, launchTime: Long, delaySeconds: Long): Result {
        HWork.scheduleAutoFreezeOnExit(packageName, userId, launchTime, delaySeconds.coerceAtLeast(1L))
        return Result.success()
    }

    companion object {
        const val KEY_USER_ID = "clone_user_id"
        const val KEY_LAUNCH_TIME = "clone_launch_time"
        private const val FREEZE_DELAY_MILLIS = 10_000L
        private const val CHECK_INTERVAL_SECONDS = 15L
    }
}
