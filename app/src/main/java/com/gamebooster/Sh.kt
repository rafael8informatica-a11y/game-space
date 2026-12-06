package com.gamebooster
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/** Acesso ao shell (ADB) via Shizuku. */
object Sh {
    private val newProc by lazy {
        Shizuku::class.java.getDeclaredMethod("newProcess",
            Array<String>::class.java, Array<String>::class.java, String::class.java).apply { isAccessible = true }
    }
    fun running() = try { Shizuku.pingBinder() } catch (e: Throwable) { false }
    fun ready() = try { running() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED } catch (e: Throwable) { false }
    fun request() { try { Shizuku.requestPermission(1) } catch (_: Throwable) {} }
    fun onPerm(cb: () -> Unit) { try { Shizuku.addRequestPermissionResultListener { _, _ -> cb() } } catch (_: Throwable) {} }

    /** Executa vários comandos numa única chamada (junte-os com "; " para reduzir idas ao serviço). */
    /** Último erro ao falar com o Shizuku (null se o último comando rodou normalmente). */
    @Volatile var lastError: String? = null

    fun exec(cmd: String): String = try {
        val pr = newProc.invoke(null, arrayOf("sh", "-c", "($cmd) 2>&1"), null, null) as Process
        val out = pr.inputStream.bufferedReader().readText(); pr.waitFor(); pr.destroy(); lastError = null; out
    } catch (e: Throwable) { val x = e.cause ?: e; lastError = "${x.javaClass.simpleName}: ${x.message ?: ""}"; "" }
}
