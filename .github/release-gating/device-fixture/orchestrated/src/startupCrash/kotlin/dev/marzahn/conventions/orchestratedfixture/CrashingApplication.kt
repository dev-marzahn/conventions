package dev.marzahn.conventions.orchestratedfixture

import android.app.Application

class CrashingApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        error("Planted: the app crashes as it starts")
    }
}
