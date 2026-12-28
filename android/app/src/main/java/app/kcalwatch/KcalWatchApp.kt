package app.kcalwatch

import android.app.Application
import app.kcalwatch.widget.KcalWidget
import app.kcalwatch.widget.RefreshWorker

class KcalWatchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // After an update of the app the schedule may be gone while the widget is still in place.
        if (KcalWidget.placed(this)) RefreshWorker.schedule(this)
    }
}
