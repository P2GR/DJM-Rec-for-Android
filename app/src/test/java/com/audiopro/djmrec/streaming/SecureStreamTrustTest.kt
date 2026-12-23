package com.audiopro.djmrec.streaming

import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SecureStreamTrustTest {
    /** Made for this test and signed by itself, so no phone trusts it. */
    private val selfSigned = CertificateFactory.getInstance("X.509").generateCertificate(
        """
            -----BEGIN CERTIFICATE-----
            MIIBqjCCAVCgAwIBAgIUbuQFg8q+T7oC9kIwTXq9c3Lc6mIwCgYIKoZIzj0EAwIw
            GzEZMBcGA1UEAwwQbGl2ZS5leGFtcGxlLmNvbTAgFw0yNjEyMjMwNzAzNTVaGA8y
            MTI2MTEyOTA3MDM1NVowGzEZMBcGA1UEAwwQbGl2ZS5leGFtcGxlLmNvbTBZMBMG
            ByqGSM49AgEGCCqGSM49AwEHA0IABNhpwGq1U5GEs2l9NyXi8Nk0NuD9HJRyTy/l
            aMIMgRAXWT/8NYOLN9bkrxfzoG/m1hgKuqKjRD823OSV5bb9qIOjcDBuMB0GA1Ud
            DgQWBBQ1f0R13QG8XOiya12dEy/+S11ZXzAfBgNVHSMEGDAWgBQ1f0R13QG8XOiy
            a12dEy/+S11ZXzAPBgNVHRMBAf8EBTADAQH/MBsGA1UdEQQUMBKCEGxpdmUuZXhh
            bXBsZS5jb20wCgYIKoZIzj0EAwIDSAAwRQIgctHDH2DTUIUhC3khAf+7b9Ypm57I
            XD3EMbER4Ewk/y4CIQCgCmlgEdLDqdWiD4cUWn6yFEpSakIQ9BLLjsfgOzN0kQ==
            -----END CERTIFICATE-----
        """.trimIndent().byteInputStream()
    ) as X509Certificate

    @Test
    fun `a certificate nobody vouches for is refused`() {
        assertFailsWith<CertificateException> { SecureStreamTrust.checkServerTrusted(arrayOf(selfSigned), "ECDHE_ECDSA") }
    }

    @Test
    fun `the name of the server is part of the check`() {
        val socket = SSLSocketFactory.getDefault().createSocket() as SSLSocket
        assertFailsWith<CertificateException> { SecureStreamTrust.checkServerTrusted(arrayOf(selfSigned), "ECDHE_ECDSA", socket) }
        assertEquals("HTTPS", socket.sslParameters.endpointIdentificationAlgorithm)
    }
}
