package com.gamebooster
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Acesso ao shell (ADB) via Shizuku. */
object Sh {
    fun running() = try { Shizuku.pingBinder() } catch (e: Throwable) { false }
    fun ready() = try { running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (e: Throwable) { false }
    fun request() { try { Shizuku.requestPermission(1) } catch (_: Throwable) {} }
    fun onPerm(cb: () -> Unit) { try { Shizuku.addRequestPermissionResultListener { _, _ -> cb() } } catch (_: Throwable) {} }

    fun exec(cmd: String): String = try {
        val m = Shizuku::class.java.getDeclaredMethod("newProcess",
            Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
        val pr = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
        val out = pr.inputStream.bufferedReader().readText(); pr.waitFor(); out
    } catch (e: Throwable) { "" }
}
