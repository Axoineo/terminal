package dev.terminalworkspace.core.data.remote

import com.jcraft.jsch.JSchAlgoNegoFailException
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.JSchSessionDisconnectException
import com.jcraft.jsch.JSchStrictKexException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.channels.UnresolvedAddressException
import java.security.GeneralSecurityException
import java.util.Collections
import java.util.IdentityHashMap
import java.util.Locale

/** Never present arbitrary exception/server text: it may contain addresses, paths or credentials. */
internal object SshFailureMessages {
    fun describe(error: Throwable): String {
        val causes = boundedCauses(error)
        causes.filterIsInstance<HostTrustException>().firstOrNull()?.let { return it.message!! }
        causes.filterIsInstance<HostKeyStoreException>().firstOrNull()?.let { return it.message!! }
        if (causes.any { it is SecurityException } || causes.filterIsInstance<SocketException>().any {
                it.hasText("permission denied", "operation not permitted", "eacces", "eperm")
            }) {
            return "Android or the network denied this connection. Check this app's local-network permission, VPN and firewall settings."
        }
        if (causes.any { it is UnknownHostException || it is UnresolvedAddressException }) {
            return "The host name could not be resolved. Check its spelling, your network or VPN, or try the server's IP address."
        }
        if (causes.any { it is SocketTimeoutException } || causes.filterIsInstance<SocketException>().any {
                it.hasText("timed out", "timeout", "etimedout")
            }) {
            return "The SSH connection timed out. Check the host and port, network or VPN, and the server's firewall; then try again."
        }
        if (causes.any { it is NoRouteToHostException } || causes.filterIsInstance<SocketException>().any {
                it.hasText("network is unreachable", "no route to host", "enetunreach", "ehostunreach")
            }) {
            return "The server is unreachable from this network. Check Wi-Fi or mobile data, the server address, and whether a VPN is required."
        }
        if (causes.filterIsInstance<ConnectException>().any { it.hasText("refused", "econnrefused") }) {
            return "The connection was refused. Check the SSH port and that an SSH server is running and reachable on it."
        }
        if (causes.any { it is ConnectException }) {
            return "Could not open a connection to the server. Check the host, SSH port and whether the SSH service is listening."
        }
        if (causes.any { it is JSchStrictKexException }) {
            return "The server's SSH key exchange does not meet this app's strict protection requirements. Update the SSH server or use a server with strict key exchange support."
        }
        causes.filterIsInstance<JSchAlgoNegoFailException>().firstOrNull()?.let {
            return when (it.algorithmName) {
                "server_host_key" -> "No compatible server host key. This version accepts ECDSA or RSA-SHA2; Ed25519-only and older RSA/SHA1-only servers are not supported."
                "kex" -> "No compatible SSH key exchange. Ask the server administrator to enable a modern ECDH or SHA-2 Diffie-Hellman method."
                else -> "The server and app have no compatible SSH encryption settings. Ask the server administrator to check SSH encryption and integrity settings."
            }
        }
        if (causes.any { it is GeneralSecurityException } || causes.filterIsInstance<JSchException>().any {
                it.message?.startsWith("There are not any available ") == true
            }) {
            return "Required SSH cryptography is unavailable on this device. Update Android or try another supported device; insecure algorithms will not be enabled."
        }
        causes.filterIsInstance<JSchException>().firstOrNull { it.hasAuthenticationFailure() }?.let {
            val methods = AUTH_METHODS.matchEntire(it.message.orEmpty())?.groupValues?.get(1)
                ?.takeIf { value -> value.length <= 512 }?.split(',')?.map(String::trim)
            return if (!methods.isNullOrEmpty() && "password" !in methods) {
                "The server requires an authentication method this version cannot complete. Only password authentication is supported; public keys, keyboard-interactive and multi-factor prompts are not yet supported."
            } else {
                "Password authentication failed. Check the username and password and whether the server permits password login for this account. Key and keyboard-interactive authentication are not yet supported."
            }
        }
        if (causes.any { it is JSchSessionDisconnectException }) {
            return "The SSH server ended the connection during setup. Ask the server administrator to check SSH access rules and server logs."
        }
        if (causes.filterIsInstance<JSchException>().any {
                it.hasText("channel is not opened", "failed to send channel request", "channel request: timeout")
            }) {
            return "SSH connected, but the server did not open an interactive terminal. Check that this account is allowed a shell and PTY, rather than SFTP or command-only access."
        }
        if (causes.filterIsInstance<JSchException>().any {
                it.hasText("invalid server's version string", "invalid protocol:", "invalid protocol(kex):", "invalid protocol(newkeys):")
            }) {
            return "The address did not complete a valid SSH handshake. Confirm that the port runs SSH rather than another service."
        }
        return "SSH setup failed. Confirm the host, port and account with the server administrator; this version needs password login, strict key exchange and an ECDSA or RSA-SHA2 host key."
    }

    private fun boundedCauses(error: Throwable): List<Throwable> {
        val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
        val result = mutableListOf<Throwable>()
        var current: Throwable? = error
        while (current != null && result.size < 16 && seen.add(current)) {
            result += current
            current = current.cause
        }
        return result
    }

    private fun Throwable.hasText(vararg values: String): Boolean {
        val text = message.orEmpty().lowercase(Locale.ROOT)
        return values.any(text::contains)
    }

    private fun JSchException.hasAuthenticationFailure() =
        message == "Auth fail" || message == "Auth cancel" || AUTH_METHODS.matches(message.orEmpty())

    private val AUTH_METHODS = Regex("Auth (?:fail|cancel) for methods '([^']*)'")
}
