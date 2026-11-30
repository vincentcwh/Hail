package com.aistra.hail.work

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.aistra.hail.HailApp.Companion.app
import com.aistra.hail.app.HailApi
import com.aistra.hail.app.HailData
import com.aistra.hail.work.AutoFreezeOnExitWorker
import java.util.concurrent.TimeUnit

object HWork {
    fun cancelWork(name: String) =
        WorkManager.getInstance(app).cancelUniqueWork(name)

    fun setDeferredFrozen(packageName: String, frozen: Boolean = true, minutes: Long) {
        WorkManager.getInstance(app).enqueueUniqueWork(
            packageName,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<FrozenWorker>().setInputData(
                workDataOf(
                    HailData.KEY_PACKAGE to packageName,
                    HailData.KEY_FROZEN to frozen
                )
            ).setInitialDelay(minutes, TimeUnit.MINUTES).build()
        )
    }

    fun scheduleAutoFreezeOnExit(packageName: String, userId: Int, launchTime: Long, delaySeconds: Long = 10L) {
        val workName = autoFreezeOnExitWorkName(packageName, userId)
        WorkManager.getInstance(app).enqueueUniqueWork(
            workName,
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AutoFreezeOnExitWorker>()
                .setInputData(
                    workDataOf(
                        HailData.KEY_PACKAGE to packageName,
                        AutoFreezeOnExitWorker.KEY_USER_ID to userId,
                        AutoFreezeOnExitWorker.KEY_LAUNCH_TIME to launchTime
                    )
                )
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .build()
        )
    }

    fun autoFreezeOnExitWorkName(packageName: String, userId: Int) =
        "auto_freeze_on_exit_${userId}_${packageName}"

    fun setAutoFreeze(screenOff: Boolean) {
        WorkManager.getInstance(app).enqueueUniqueWork(
            HailApi.ACTION_FREEZE_ALL,
            ExistingWorkPolicy.REPLACE,  // in case the old task has not been executed...
            OneTimeWorkRequestBuilder<AutoFreezeWorker>().run {
                if (screenOff) setInitialDelay(HailData.autoFreezeDelay, TimeUnit.MINUTES)
                setInputData(workDataOf(HailData.ACTION_LOCK to screenOff))
                build()
            }
        )
    }
}