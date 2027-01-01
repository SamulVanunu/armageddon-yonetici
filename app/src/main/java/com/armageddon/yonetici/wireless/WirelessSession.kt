package com.armageddon.yonetici.wireless

import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.util.Date
import java.util.concurrent.TimeUnit
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

/** LibADB caches a process-wide TLS context; keep the in-memory key consistent for that process. */
private object WirelessCredentials {
    val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
    val certificate = run {
        val name = X500Name("CN=Armageddon Local Preview")
        val now = System.currentTimeMillis()
        val cert = JcaX509v3CertificateBuilder(
            name, BigInteger(128, SecureRandom()).add(BigInteger.ONE),
            Date(now - 60000), Date(now + 86400000), name, keyPair.public
        ).build(JcaContentSignerBuilder("SHA256withRSA").build(keyPair.private))
        JcaX509CertificateConverter().getCertificate(cert)
    }
}

/** A same-device read-only ADB session; key is never written to disk. */
internal class WirelessSession : Closeable {
    private val manager = object : AbsAdbConnectionManager() {
        override fun getPrivateKey(): PrivateKey = WirelessCredentials.keyPair.private
        override fun getCertificate(): Certificate = WirelessCredentials.certificate
        override fun getDeviceName(): String = "Armageddon Local Preview"
    }.apply {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(10L, TimeUnit.SECONDS)
        setThrowOnUnauthorised(true)
    }
    private var pairedPort = 0
    private var connected = false
    @Volatile private var closed = false

    fun pair(port: Int, code: String) {
        check(Build.VERSION.SDK_INT >= 30 && !closed && pairedPort == 0)
        require(LocalSync.port(port.toString()) == port && LocalSync.code(code))
        if (!manager.pair("127.0.0.1", port, code)) throw IOException("Pairing rejected")
        pairedPort = port
    }

    fun connect(port: Int) {
        check(!closed && pairedPort != 0 && !connected)
        require(LocalSync.port(port.toString()) == port && port != pairedPort)
        if (!manager.connect("127.0.0.1", port) || manager.adbConnection?.isConnectionEstablished != true) {
            manager.disconnect()
            throw IOException("Connection not established")
        }
        connected = true
    }

    private fun <T> sync(operation: (java.io.InputStream, OutputStream) -> T): T {
        check(!closed && connected)
        // The only service exposed to this app's UI. Do not generalize this to shell or remote hosts.
        manager.openStream("sync:").use { stream ->
            return operation(stream.openInputStream(), stream.openOutputStream())
        }
    }

    fun list(user: Int, relative: String) = sync { i, o -> LocalSync.list(i, o, user, relative) }
    fun copy(user: Int, relative: String, destination: OutputStream, cancelled: () -> Unit) =
        sync { i, o -> LocalSync.copy(i, o, user, relative, destination, cancelled) }

    override fun close() {
        closed = true
        runCatching { manager.disconnect() }
        // Do not destroy the process-wide TLS key. It is only held in memory, never serialized.
        // The OS pairing entry can be forgotten in Settings.
    }
}
