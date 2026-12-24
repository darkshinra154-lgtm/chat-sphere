package com.example

import android.app.Application
import com.example.data.local.AppDatabase
import com.example.data.local.PreferencesStore
import com.example.data.remote.DigitalApiClient
import com.example.data.repository.DigitalRepository

class DigitalApplication : Application() {
    lateinit var repository: DigitalRepository
        private set

    override fun onCreate() {
        super.onCreate()
        val db = AppDatabase.get(this)
        val prefs = PreferencesStore(this)
        val api = DigitalApiClient()
        repository = DigitalRepository(db, prefs, api)
    }
}
