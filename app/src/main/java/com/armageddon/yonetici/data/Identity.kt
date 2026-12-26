package com.armageddon.yonetici.data

import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Bu cihazın yerel ağdaki kimliği: bir kez üretilen anahtar ve kendi imzaladığı sertifika. Cihazlar birbirini
 * sertifikanın parmak iziyle tanır; LocalSend'in kullandığı yöntem budur. Anahtar uygulamanın özel alanında durur.
 */
class Identity private constructor(private val key: PrivateKey, val cert: X509Certificate) {
    val fingerprint = fingerprintOf(cert)

    val ssl: SSLContext by lazy {
        val km = object : X509ExtendedKeyManager() {
            // Karşı taraf hangi imzalayanları beklediğini yazsa da her zaman kendi sertifikamız sunulur.
            private val me = "me"
            override fun getClientAliases(t: String?, i: Array<out Principal>?) = arrayOf(me)
            override fun chooseClientAlias(t: Array<out String>?, i: Array<out Principal>?, s: Socket?) = me
            override fun chooseEngineClientAlias(t: Array<out String>?, i: Array<out Principal>?, e: SSLEngine?) = me
            override fun getServerAliases(t: String?, i: Array<out Principal>?) = arrayOf(me)
            override fun chooseServerAlias(t: String?, i: Array<out Principal>?, s: Socket?) = me.takeIf { t == null || t.contains("RSA") }
            override fun chooseEngineServerAlias(t: String?, i: Array<out Principal>?, e: SSLEngine?) = me.takeIf { t == null || t.contains("RSA") }
            override fun getCertificateChain(a: String?) = arrayOf(cert)
            override fun getPrivateKey(a: String?) = key
        }
        val tm = object : X509ExtendedTrustManager() {
            // Kendi imzalı sertifikalarda güven zinciri olmaz: imza ve tarih burada, kimlik parmak iziyle denetlenir.
            private fun check(c: Array<out X509Certificate>?) { val x = c?.firstOrNull() ?: throw CertificateException("none"); x.checkValidity(); try { x.verify(x.publicKey) } catch (e: Exception) { throw CertificateException(e) } }
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) = check(c)
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) = check(c)
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) = check(c)
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) = check(c)
            override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) = check(c)
            override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) = check(c)
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
        }
        SSLContext.getInstance("TLS").apply { init(arrayOf(km), arrayOf(tm), SecureRandom()) }
    }

    companion object {
        fun fingerprintOf(c: X509Certificate): String = MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString("") { "%02X".format(it) }

        fun load(dir: File): Identity {
            val k = File(dir, "kimlik.key"); val c = File(dir, "kimlik.crt")
            runCatching {
                val cert = CertificateFactory.getInstance("X.509").generateCertificate(c.inputStream().use { ByteArrayInputStream(it.readBytes()) }) as X509Certificate
                return Identity(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(k.readBytes())), cert)
            }
            dir.mkdirs()
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val alg = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
            val who = X500Name("CN=Armageddon")
            val tbs = V3TBSCertificateGenerator().apply {
                setSerialNumber(ASN1Integer(BigInteger(120, SecureRandom()).setBit(1))); setIssuer(who); setSubject(who); setSignature(alg)
                // Cihaz saatleri birkaç yıl geri kalmış olabilir.
                setStartDate(Time(Date(1_262_304_000_000L))); setEndDate(Time(Date(2_524_608_000_000L)))
                setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
            }.generateTBSCertificate()
            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(pair.private); update(tbs.getEncoded("DER")) }.sign()
            val der = DERSequence(ASN1EncodableVector().apply { add(tbs); add(alg); add(DERBitString(sig)) }).getEncoded("DER")
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
            k.writeBytes(pair.private.encoded); c.writeBytes(der)
            return Identity(pair.private, cert)
        }
    }
}
