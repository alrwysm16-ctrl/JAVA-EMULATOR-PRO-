package com.example

import android.app.Application
import android.os.Looper
import androidx.room.Room
import com.example.data.AppDatabase
import com.example.data.EmulatorRepository
import com.example.data.SettingsDataStore
import com.example.gamepad.GamepadControllerManager
import com.example.j2me.engine.DiagnosticsLogger
import com.example.j2me.engine.DiagnosticLogLevel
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

        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            val isMainThread = Looper.getMainLooper().thread === thread
            if (!isMainThread) {
                runCatching {
                    engine.handleUncaughtBackgroundException(thread.name, throwable)
                }
                return@setDefaultUncaughtExceptionHandler
            }
            runCatching {
                DiagnosticsLogger.log(
                    "APP-CRASH",
                    "Main thread uncaught exception: ${throwable.message}",
                    DiagnosticLogLevel.ERROR
                )
                engine.crashReportManager.recordCrash(
                    gameId = "main_ui",
                    gameTitle = "JAVA EMULATOR PRO",
                    stage = "MAIN_THREAD",
                    errorType = throwable::class.java.simpleName,
                    message = throwable.message ?: "Main UI exception",
                    throwable = throwable
                )
                engine.stop()
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }
}
