package il.yair.weather

import android.net.http.X509TrustManagerExtensions
import kav.kavapp.api.Kav
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Who Weather believes is IMS. Android's own certificates first, as for any app; when they don't vouch for the
 * connection, two more are asked. First the public root IMS's own certificate comes from, Sectigo's "Public Server
 * Authentication Root R46" of 2021, which phones with Android 13 or older may not have (a rider's Android 12 phone
 * refused IMS without it); it's built in below, and is the same one Mozilla and newer Androids carry. Then the
 * certificates the rider installed on the phone themselves (Settings › Security › Encryption &
 * credentials) are asked too, as a browser does. That's what an ad blocker that filters secure traffic (AdGuard's
 * HTTPS filtering) or a content filter (NetFree, Rimon, Etrog…) needs: it opens the connection to IMS itself and
 * hands on IMS's answer under a certificate of its own, which the rider installed. Only Weather's own requests, which
 * all go to ims.gov.il, use this; Kav and other extensions are untouched, and the name is still checked against
 * ims.gov.il as always, and a redirect to another site is never followed.
 */
object Trust {

    private const val HOST = "ims.gov.il"

    @Volatile private var built = false
    @Volatile private var socketFactory: SSLSocketFactory? = null
    @Volatile private var saidUserCa = false
    @Volatile private var saidRoot = false

    /** The socket factory for Weather's requests, or null to use Android's own (nothing to add, or it failed). */
    fun factory(kav: Kav): SSLSocketFactory? {
        if (built) return socketFactory
        synchronized(this) {
            if (built) return socketFactory
            socketFactory = try { build(kav) } catch (e: Exception) { kav.log("only Android's own certificates are used: $e"); null }
            built = true
            return socketFactory
        }
    }

    /** Read the phone's certificates again next time: before each new try after a failure, as the rider may have added one. */
    fun reset() { built = false }

    private fun build(kav: Kav): SSLSocketFactory? {
        val system = trustManager(null) ?: return null
        // Told which site it's for, as Android asks of an app (Kav) that sets rules for some sites.
        val android = try { X509TrustManagerExtensions(system) } catch (e: IllegalArgumentException) { null }
        val user = try { installed() } catch (e: Exception) { kav.log("the phone's own certificates can't be read: $e"); null }
        val ims = trustManager(KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null); setCertificateEntry("r46", root()) })
        if (user == null && ims == null) return null
        val both = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    if (android != null) android.checkServerTrusted(chain, authType, HOST) else system.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    if (vouches(ims, chain, authType)) {
                        if (!saidRoot) { saidRoot = true; kav.log("this phone doesn't know the root of IMS's certificate, so Weather's own copy of it is used") }
                        return
                    }
                    if (!vouches(user, chain, authType)) throw e
                    if (!saidUserCa) {
                        saidUserCa = true
                        kav.log("IMS reached through a certificate installed on this phone (an ad blocker or filter): " +
                            (chain.lastOrNull()?.issuerX500Principal?.name?.take(120) ?: "?"))
                    }
                }
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + (ims?.acceptedIssuers ?: emptyArray()) + (user?.acceptedIssuers ?: emptyArray())
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf(both), null)
        return ctx.socketFactory
    }

    /** The certificates the rider installed on the phone; null when there are none. */
    private fun installed(): X509TrustManager? {
        val phone = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val mine = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        for (alias in phone.aliases()) {
            if (!alias.startsWith("user:")) continue
            mine.setCertificateEntry(alias, phone.getCertificate(alias) ?: continue)
        }
        return if (mine.size() > 0) trustManager(mine) else null
    }

    private fun trustManager(ks: KeyStore?): X509TrustManager? {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(ks)
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
    }

    private fun vouches(by: X509TrustManager?, chain: Array<X509Certificate>, authType: String): Boolean =
        by != null && try { by.checkServerTrusted(chain, authType); true } catch (e: CertificateException) { false }

    private fun root(): X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(ROOT_R46.trimIndent().byteInputStream()) as X509Certificate

    /**
     * Sectigo Public Server Authentication Root R46, valid until March 21, 2046. SHA-256
     * 7B:B6:47:A6:2A:EE:AC:88:BF:25:7A:A5:22:D0:1F:FE:A3:95:E0:AB:45:C7:3F:93:F6:56:54:EC:38:F2:5A:06.
     */
    private const val ROOT_R46 = """
        -----BEGIN CERTIFICATE-----
        MIIFijCCA3KgAwIBAgIQdY39i658BwD6qSWn4cetFDANBgkqhkiG9w0BAQwFADBf
        MQswCQYDVQQGEwJHQjEYMBYGA1UEChMPU2VjdGlnbyBMaW1pdGVkMTYwNAYDVQQD
        Ey1TZWN0aWdvIFB1YmxpYyBTZXJ2ZXIgQXV0aGVudGljYXRpb24gUm9vdCBSNDYw
        HhcNMjEwMzIyMDAwMDAwWhcNNDYwMzIxMjM1OTU5WjBfMQswCQYDVQQGEwJHQjEY
        MBYGA1UEChMPU2VjdGlnbyBMaW1pdGVkMTYwNAYDVQQDEy1TZWN0aWdvIFB1Ymxp
        YyBTZXJ2ZXIgQXV0aGVudGljYXRpb24gUm9vdCBSNDYwggIiMA0GCSqGSIb3DQEB
        AQUAA4ICDwAwggIKAoICAQCTvtU2UnXYASOgHEdCSe5jtrch/cSV1UgrJnwUUxDa
        ef0rty2k1Cz66jLdScK5vQ9IPXtamFSvnl0xdE8H/FAh3aTPaE8bEmNtJZlMKpnz
        SDBh+oF8HqcIStw+KxwfGExxqjWMrfhu6DtK2eWUAtaJhBOqbchPM8xQljeSM9xf
        iOefVNlI8JhD1mb9nxc4Q8UBUQvX4yMPFF1bFOdLvt30yNoDN9HWOaEhUTCDsG3X
        ME6WW5HwcCSrv0WBZEMNvSE6Lzzpng3LILVCJ8zab5vuZDCQOc2TZYEhMbUjUDM3
        IuM47fgxMMxF/mL50V0yeUKH32rMVhlATc6qu/m1dkmU8Sf4kaWD5QazYw6A3OAS
        VYCmO2a0OYctyPDQ0RTp5A1NDvZdV3LFOxxHVp3i1fuBYYzMTYCQNFu31xR13NgE
        SJ/AwSiItOkcyqex8Va3e0lMWeUgFaiEAin6OJRpmkkGj80feRQXEgyDet4fsZfu
        +Zd4KKTIRJLpfSYFplhym3kT2BFfrsU4YjRosoYwjviQYZ4ybPUHNs2iTG7sijbt
        8uaZFURww3y8nDnAtOFr94MlI1fZEoDlSfB1D++N6xybVCi0ITz8fAr/73trdf+L
        HaAZBav6+CuBQug4urv7qv094PPK306Xlynt8xhW6aWWrL3DkJiy4Pmi1KZHQ3xt
        zwIDAQABo0IwQDAdBgNVHQ4EFgQUVnNYZJX5khqwEioEYnmhQBWIIUkwDgYDVR0P
        AQH/BAQDAgGGMA8GA1UdEwEB/wQFMAMBAf8wDQYJKoZIhvcNAQEMBQADggIBAC9c
        mTz8Bl6MlC5w6tIyMY208FHVvArzZJ8HXtXBc2hkeqK5Duj5XYUtqDdFqij0lgVQ
        YKlJfp/imTYpE0RHap1VIDzYm/EDMrraQKFz6oOht0SmDpkBm+S8f74TlH7Kph52
        gDY9hAaLMyZlbcp+nv4fjFg4exqDsQ+8FxG75gbMY/qB8oFM2gsQa6H61SilzwZA
        Fv97fRheORKkU55+MkIQpiGRqRxOF3yEvJ+M0ejf5lG5Nkc/kLnHvALcWxxPDkjB
        JYOcCj+esQMzEhonrPcibCTRAUH4WAP+JWgiH5paPHxsnnVI84HxZmduTILA7rpX
        DhjvLpr3Etiga+kFpaHpaPi8TD8SHkXoUsCjvxInebnMMTzD9joiFgOgyY9mpFui
        TdaBJQbpdqQACj7LzTWb4OE4y2BThihCQRxEV+ioratF4yUQvNs+ZUH7G6aXD+u5
        dHn5HrwdVw1Hr8Mvn4dGp+smWg9WY7ViYG4A++MnESLn/pmPNPW56MORcr3Ywx65
        LvKRRFHQV80MNNVIIb/bE/FmJUNS0nAiNs2fxBx1IK1jcmMGDw4nztJqDby1ORrp
        0XZ60Vzk50lJLVU3aPAaOpg+VBeHVOmmJ1CJeyAvP/+/oYtKR5j/K3tJPsMpRmAY
        QqszKbrAKbkTidOIijlBO8n9pu0f9GBj39ItVQGL
        -----END CERTIFICATE-----
    """
}
