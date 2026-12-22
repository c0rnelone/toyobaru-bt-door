package com.toyobaru.btdoor.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.net.NetworkInterface
import java.util.UUID

object BtHelpers {
    // UUIDs iAP2 verificados (skill bt-iap2-2026-12-21): accesorio …cacaff,
    // dispositivo/iPhone …cafe. SPP estándar como control.
    val UUID_IAP2_ACC: UUID = UUID.fromString("00000000-deca-fade-deca-deafdecacaff")
    val UUID_IAP2_DEV: UUID = UUID.fromString("00000000-deca-fade-deca-deafdecacafe")
    val UUID_SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    val DEFAULT_PROBE: List<UUID> = listOf(UUID_IAP2_ACC, UUID_IAP2_DEV, UUID_SPP)

    fun hexToBytes(s: String): ByteArray {
        val clean = s.replace(" ", "").replace(":", "")
            .replace("0x", "").replace("0X", "").replace("-", "")
        require(clean.length % 2 == 0) { "hex con longitud impar: ${clean.length}" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    fun bytesToHex(b: ByteArray, spaced: Boolean = true): String {
        val sb = StringBuilder()
        for (x in b) {
            if (spaced && sb.isNotEmpty()) sb.append(' ')
            sb.append(String.format("%02X", x.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun ipv4List(): List<String> {
        val out = mutableListOf<String>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val ia = addrs.nextElement()
                    if (ia is java.net.Inet4Address && !ia.isLoopbackAddress) {
                        val h = ia.hostAddress
                        if (h != null && h !in out) out.add(h)
                    }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    @SuppressLint("MissingPermission")
    fun adapter(ctx: Context): BluetoothAdapter? =
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun hasBtPermissions(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 31) {
            return ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true // BLUETOOTH/BLUETOOTH_ADMIN son install-time en <=30
    }

    fun runtimePermissionsToRequest(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            emptyArray()
        }
}
