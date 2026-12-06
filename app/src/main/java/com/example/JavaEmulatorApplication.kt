package com.example

import android.app.Application
import androidx.room.Room
import com.example.data.AppDatabase
import com.example.data.EmulatorRepository
import com.example.data.SettingsDataStore
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.engine.J2meEngine

class JavaEmulatorApplication : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var settingsStore: SettingsDataStore
        private set

    lateinit var repository: EmulatorRepository
        private set

    lateinit var engine: J2meEngine
        private set

    lateinit var gamepadManager: GamepadControllerManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = Room.databaseBuilder(
            applicationContext,
            AppDatabase::class.java,
            "java_emulator_pro.db"
        )
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .build()
        settingsStore = SettingsDataStore(applicationContext)
        repository = EmulatorRepository(applicationContext, database, settingsStore)
        engine = J2meEngine(applicationContext)
        gamepadManager = GamepadControllerManager(applicationContext)
    }
}
