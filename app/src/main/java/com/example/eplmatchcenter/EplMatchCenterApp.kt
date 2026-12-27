package com.example.eplmatchcenter

import android.app.Application
import com.example.eplmatchcenter.di.ServiceLocator
import com.example.eplmatchcenter.worker.MatchRefreshWorker

class EplMatchCenterApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ServiceLocator.init(this)
        // Periodic background refresh (>= 15 min; Android may defer execution).
        MatchRefreshWorker.ensureScheduled(this)
        // Refresh on initial app launch (network-constrained one-off).
        MatchRefreshWorker.enqueueOneTime(this)
    }
}
