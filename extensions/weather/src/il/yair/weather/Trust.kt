package il.yair.weather

import kav.kavapp.api.Kav
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Who Weather believes is IMS. Android's own certificates first, as for any app; when they don't vouch for the
 * connection, the certificates the rider installed on the phone themselves (Settings › Security › Encryption &
 * credentials) are asked too, as a browser does. That's what an ad blocker that filters secure traffic (AdGuard's
 * HTTPS filtering) or a content filter (NetFree, Rimon, Etrog…) needs: it opens the connection to IMS itself and
 * hands on IMS's answer under a certificate of its own, which the rider installed. Only Weather's own requests, which
 * all go to ims.gov.il, use this; Kav and other extensions are untouched, and the name is still checked against
 * ims.gov.il as always.
 */
object Trust {

    @Volatile private var built = false
    @Volatile private var socketFactory: SSLSocketFactory? = null
    @Volatile private var saidUserCa = false

    /** The socket factory for Weather's requests, or null to use Android's own (nothing to add, or it failed). */
    fun factory(kav: Kav): SSLSocketFactory? {
        if (built) return socketFactory
        synchronized(this) {
            if (built) return socketFactory
            socketFactory = try { build(kav) } catch (e: Exception) { kav.log("phone's own certificates not used: $e"); null }
            built = true
            return socketFactory
        }
    }

    /** Read the phone's certificates again next time (the connection changed; the rider may have added one). */
    fun reset() { built = false }

    private fun build(kav: Kav): SSLSocketFactory? {
        val system = trustManager(null) ?: return null
        val phone = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val mine = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        var count = 0
        for (alias in phone.aliases()) {
            if (!alias.startsWith("user:")) continue
            val cert = phone.getCertificate(alias) ?: continue
            mine.setCertificateEntry(alias, cert)
            count++
        }
        if (count == 0) return null
        val user = trustManager(mine) ?: return null
        val both = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    system.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    try { user.checkServerTrusted(chain, authType) } catch (e2: CertificateException) { throw e }
                    if (!saidUserCa) {
                        saidUserCa = true
                        kav.log("IMS reached through a certificate installed on this phone (an ad blocker or filter): " +
                            (chain.lastOrNull()?.issuerX500Principal?.name?.take(120) ?: "?"))
                    }
                }
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + user.acceptedIssuers
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(both), null)
        return ctx.socketFactory
    }

    private fun trustManager(ks: KeyStore?): X509TrustManager? {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(ks)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
    }
}
