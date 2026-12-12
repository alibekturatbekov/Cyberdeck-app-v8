package com.cyberdeck.bridge

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Запасной поиск устройств — ТОЛЬКО если уведомления от дисплея/камеры не доходят до телефона.
 * Один аккуратный проход (по одному короткому запросу на адрес), не чаще раза в минуту.
 */
object Discovery {
    /** Адрес «домашней» сети: частный, link-local или CGNAT (некоторые телефоны раздают точку доступа из 100.64.x / 192.0.0.x). */
    fun isLan(a: InetAddress): Boolean {
        if (a.isSiteLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress) return true
        val b = a.address
        if (b.size != 4) return false
        val b0 = b[0].toInt() and 255
        val b1 = b[1].toInt() and 255
        val b2 = b[2].toInt() and 255
        return (b0 == 100 && b1 in 64..127) || (b0 == 192 && b1 == 0 && b2 == 0)
    }

    class Sub(val prefix: String, val own: Int, val name: String)

    /** Подсети самого телефона (точка доступа и Wi-Fi), мобильный интернет пропускаем. */
    fun subnets(): List<Sub> {
        val out = ArrayList<Sub>()
        try {
            val en = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in en) {
                if (!ni.isUp || ni.isLoopback) continue
                val n = ni.name.lowercase()
                if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("v4-") || n.startsWith("dummy") ||
                    n.startsWith("tun") || n.startsWith("p2p") || n.startsWith("lo")) continue
                for (ia in ni.interfaceAddresses) {
                    val a = ia.address
                    if (a is Inet4Address && isLan(a)) {
                        val b = a.address
                        val prefix = "${b[0].toInt() and 255}.${b[1].toInt() and 255}.${b[2].toInt() and 255}"
                        if (out.none { it.prefix == prefix }) out.add(Sub(prefix, b[3].toInt() and 255, ni.name))
                    }
                }
            }
        } catch (_: Exception) {}
        return out.sortedBy { s ->
            val n = s.name.lowercase()
            if (n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") || n == "wlan1") 0 else 1
        }
    }

    /** Для экрана диагностики: собственные адреса телефона. */
    fun myAddresses(): String = subnets().joinToString(", ") { "${it.prefix}.${it.own} (${it.name})" }

    private fun isDisplay(ip: String): Boolean {
        val pin = java.net.URLEncoder.encode(Cfg.pin, "UTF-8")
        val r = Net.get("http://$ip/api/state?pin=$pin", 800, 1800, 2048) ?: return false
        val t = r.text()
        return (r.code == 200 && t.contains("\"ok\":true") && t.contains("\"notes\"")) ||
            (r.code == 401 && t.contains("wrong PIN"))
    }

    /** Возвращает (камера, дисплей); что не нашлось — null. */
    fun scan(needCam: Boolean, needDisp: Boolean, aborted: () -> Boolean): Pair<String?, String?> {
        val cam = AtomicReference<String?>(null)
        val disp = AtomicReference<String?>(null)
        val subs = subnets()
        if (subs.isEmpty()) { AppLog.i("поиск: нет подходящей сети (включена ли точка доступа?)"); return Pair(null, null) }
        for (s in subs) {
            AppLog.i("поиск в ${s.prefix}.0/24 (${s.name})")
            val pool = Executors.newFixedThreadPool(24) { r -> Thread(r, "scan").apply { isDaemon = true } }
            val latch = CountDownLatch(254)
            for (h in 1..254) {
                if (h == s.own) { latch.countDown(); continue }
                val ip = "${s.prefix}.$h"
                pool.execute {
                    try {
                        val satisfied = (!needCam || cam.get() != null) && (!needDisp || disp.get() != null)
                        if (aborted() || satisfied) return@execute
                        val r = Net.get("http://$ip/status", 450, 1500, 4096) ?: return@execute
                        val cs = if (r.code == 200 && r.text().contains("\"framesize\"") && r.text().contains("\"photo\"")) ip else null
                        if (cs != null) { if (needCam) cam.compareAndSet(null, ip); return@execute }
                        // у дисплея нет /status: WebServer отвечает 404 «not found»
                        if (needDisp && r.code == 404 && isDisplay(ip)) disp.compareAndSet(null, ip)
                    } catch (_: Throwable) {
                    } finally { latch.countDown() }
                }
            }
            try { latch.await(15, TimeUnit.SECONDS) } catch (_: InterruptedException) {}
            pool.shutdownNow()
            if ((!needCam || cam.get() != null) && (!needDisp || disp.get() != null)) break
            if (aborted()) break
        }
        return Pair(cam.get(), disp.get())
    }
}
