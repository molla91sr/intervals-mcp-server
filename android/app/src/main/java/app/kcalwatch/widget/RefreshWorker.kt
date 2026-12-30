package app.kcalwatch.widget

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.kcalwatch.data.DayLoader
import app.kcalwatch.data.Outbox
import app.kcalwatch.data.Store
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit

/** Loads the day from both sites, then draws the widget anew. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        try {
            if (store.configured) {
                val snapshot = DayLoader(store).load(LocalDate.now())
                store.snapshot = snapshot
                Outbox(store).send(snapshot.activities)
            }
        } finally {
            // Also after a failure: the word "refreshing" must not stay.
            KcalWidget.redraw(applicationContext)
            scheduleMidnight(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val NOW = "refresh-now"
        private const val REGULAR = "refresh-regular"
        private const val MIDNIGHT = "refresh-midnight"
        private const val EVERY_MINUTES = 30L

        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun now(context: Context) {
            // No network constraint: offline the run ends at once and the display says so.
            WorkManager.getInstance(context).enqueueUniqueWork(
                NOW,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>().build(),
            )
        }

        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                REGULAR,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RefreshWorker>(EVERY_MINUTES, TimeUnit.MINUTES)
                    .setConstraints(online)
                    .build(),
            )
            scheduleMidnight(context)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).run {
                cancelUniqueWork(REGULAR)
                cancelUniqueWork(MIDNIGHT)
            }
        }

        /** A new day starts from zero, without waiting for the next regular run. */
        private fun scheduleMidnight(context: Context) {
            if (!KcalWidget.placed(context)) return
            val now = LocalDateTime.now()
            val wait = Duration.between(now, now.toLocalDate().plusDays(1).atTime(0, 1))
            WorkManager.getInstance(context).enqueueUniqueWork(
                MIDNIGHT,
                // One is enough. After the midnight run itself, the next regular one sets the next.
                ExistingWorkPolicy.KEEP,
                OneTimeWorkRequestBuilder<RefreshWorker>()
                    .setInitialDelay(wait.toMillis(), TimeUnit.MILLISECONDS)
                    .build(),
            )
        }
    }
}
