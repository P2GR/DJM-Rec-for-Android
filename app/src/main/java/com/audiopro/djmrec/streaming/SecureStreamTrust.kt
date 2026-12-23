package com.audiopro.djmrec.streaming

import android.annotation.SuppressLint
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import java.net.Socket
import java.security.KeyStore
import java.security.cert.X509Certificate
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Two things RootEncoder 2.7.2 leaves out on rtmps: the certificate must belong to the server we asked for, and
 * a network that silently died must end the connection, or its stuck writer holds up every reconnect.
 * shortcut: set from the certificate check, the only place that gets the socket; drop this with RootEncoder 2.8.2, which does both.
 */
@SuppressLint("CustomX509TrustManager") // every decision stays with Android's own trust manager
internal object SecureStreamTrust : X509ExtendedTrustManager() {
    private const val UNANSWERED_LIMIT_MS = 10_000

    private val android = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        .apply { init(null as KeyStore?) }.trustManagers.filterIsInstance<X509ExtendedTrustManager>().first()

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) {
        (socket as SSLSocket).sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        android.checkServerTrusted(chain, authType, socket)
        // Without this limit a stream still works, it only reconnects later.
        runCatching {
            ParcelFileDescriptor.fromSocket(socket).use {
                Os.setsockoptInt(it.fileDescriptor, OsConstants.IPPROTO_TCP, OsConstants.TCP_USER_TIMEOUT, UNANSWERED_LIMIT_MS)
            }
        }
    }

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = android.checkServerTrusted(chain, authType)
    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
        android.checkServerTrusted(chain, authType, engine)
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = android.checkClientTrusted(chain, authType)
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, socket: Socket) =
        android.checkClientTrusted(chain, authType, socket)
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String, engine: SSLEngine) =
        android.checkClientTrusted(chain, authType, engine)
    override fun getAcceptedIssuers(): Array<X509Certificate> = android.acceptedIssuers
}
