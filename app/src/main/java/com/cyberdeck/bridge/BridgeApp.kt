package com.cyberdeck.bridge

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper

class BridgeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = applicationContext
        installCrashShield()
    }

    /**
     * Служба доступности живёт в одном процессе с приложением: любое падение приложения роняет и её,
     * и Android пишет «сервис работает некорректно». Поэтому исключения в потоках и в главном цикле
     * записываются в журнал и не убивают процесс.
     */
    private fun installCrashShield() {
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { AppLog.i("сбой в потоке ${t.name}: $e") } catch (_: Throwable) {}
            if (t !== Looper.getMainLooper().thread && t.name != "main") return@setDefaultUncaughtExceptionHandler   // фоновый поток умер — процесс жив
            try { AppLog.i("сбой главного потока: $e") } catch (_: Throwable) { old?.uncaughtException(t, e) }
        }
        Handler(Looper.getMainLooper()).post {
            while (true) {
                try { Looper.loop() } catch (e: Throwable) {
                    try { AppLog.i("сбой интерфейса (процесс сохранён): $e") } catch (_: Throwable) {}
                }
            }
        }
    }

    companion object {
        lateinit var ctx: Context
            private set
    }
}
