package id.nextlaga.app

import android.app.Application
import id.nextlaga.app.di.ServiceLocator
import id.nextlaga.app.worker.MatchRefreshWorker

class NextLagaApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        // Periodic background refresh (>= 15 min; Android may defer execution).
        MatchRefreshWorker.ensureScheduled(this)
        // Refresh on initial app launch (network-constrained one-off).
        MatchRefreshWorker.enqueueOneTime(this)
    }
}
