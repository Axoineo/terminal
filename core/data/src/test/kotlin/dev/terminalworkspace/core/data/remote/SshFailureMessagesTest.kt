package dev.terminalworkspace.core.data.remote

import com.jcraft.jsch.JSchAlgoNegoFailException
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.JSchStrictKexException
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.NoSuchAlgorithmException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SshFailureMessagesTest {
    @Test fun wrappedDnsFailureIdentifiesResolutionWithoutDisclosingHostOrCredentials() {
        val message = SshFailureMessages.describe(wrapped(UnknownHostException(PRIVATE)))
        assertTrue(message.contains("could not be resolved"))
        assertTrue(message.contains("IP address"))
        assertRedacted(message)
    }

    @Test fun socketFailuresOfferDifferentRecoverySteps() {
        val refused = SshFailureMessages.describe(wrapped(ConnectException("Connection refused: $PRIVATE")))
        val timedOut = SshFailureMessages.describe(wrapped(SocketTimeoutException(PRIVATE)))
        val unreachable = SshFailureMessages.describe(wrapped(NoRouteToHostException(PRIVATE)))
        val denied = SshFailureMessages.describe(wrapped(SocketException("EACCES: $PRIVATE")))
        assertTrue(refused.contains("connection was refused"))
        assertTrue(refused.contains("SSH port"))
        assertTrue(timedOut.contains("timed out"))
        assertTrue(unreachable.contains("unreachable"))
        assertTrue(denied.contains("local-network permission"))
        listOf(refused, timedOut, unreachable, denied).forEach(::assertRedacted)
    }

    @Test fun wrappedAuthenticationFailureDistinguishesUnsupportedServerMethods() {
        val password = SshFailureMessages.describe(wrapped(JSchException("Auth fail for methods 'publickey,password'")))
        val keysOnly = SshFailureMessages.describe(wrapped(JSchException("Auth fail for methods 'publickey'")))
        val interactive = SshFailureMessages.describe(wrapped(JSchException("Auth fail for methods 'keyboard-interactive'")))
        assertTrue(password.contains("Check the username and password"))
        assertTrue(keysOnly.contains("requires an authentication method"))
        assertEquals(keysOnly, interactive)
        listOf(password, keysOnly, interactive).forEach(::assertRedacted)
    }

    @Test fun strictKeyExchangeAndHostKeyNegotiationKeepPolicyAndHideServerProposals() {
        // Pinned JSch exposes these types, but keeps their constructors package-private.
        val strict = JSchStrictKexException::class.java.getDeclaredConstructor(String::class.java)
            .apply { isAccessible = true }.newInstance("Strict KEX not supported by server: $PRIVATE")
        val hostKey = JSchAlgoNegoFailException::class.java.getDeclaredConstructor(
            Int::class.javaPrimitiveType, String::class.java, String::class.java,
        ).apply { isAccessible = true }.newInstance(1, "ecdsa-sha2-nistp256", PRIVATE)
        val strictMessage = SshFailureMessages.describe(wrapped(strict))
        val keyMessage = SshFailureMessages.describe(wrapped(hostKey))
        assertTrue(strictMessage.contains("strict protection requirements"))
        assertTrue(keyMessage.contains("No compatible server host key"))
        assertTrue(keyMessage.contains("Ed25519-only"))
        assertRedacted(strictMessage)
        assertRedacted(keyMessage)
    }

    @Test fun missingDeviceProviderIsNotReportedAsWrongPassword() {
        val message = SshFailureMessages.describe(wrapped(NoSuchAlgorithmException(PRIVATE)))
        assertTrue(message.contains("cryptography is unavailable on this device"))
        assertFalse(message.contains("Password authentication failed"))
        assertRedacted(message)
    }

    @Test fun trustedHostAndStorageMessagesSurviveLibraryWrapping() {
        val changed = "The saved host key has changed. Connection refused; verify the server independently."
        val storage = "The private host-key store is damaged. Connection refused; saved host-key verification will not be bypassed."
        assertEquals(changed, SshFailureMessages.describe(wrapped(HostTrustException(changed))))
        assertEquals(storage, SshFailureMessages.describe(wrapped(HostKeyStoreException(storage, IOException(PRIVATE)))))
    }

    @Test fun shellAndNonSshPortFailuresHaveSpecificGuidance() {
        val shell = SshFailureMessages.describe(wrapped(JSchException("channel is not opened.")))
        val protocol = SshFailureMessages.describe(wrapped(JSchException("invalid server's version string")))
        assertTrue(shell.contains("allowed a shell and PTY"))
        assertTrue(protocol.contains("port runs SSH"))
        assertRedacted(shell)
        assertRedacted(protocol)
    }

    @Test(timeout = 1_000) fun unknownMessagesAndCyclicCausesAreBoundedAndRedacted() {
        val first = IOException(PRIVATE)
        val second = IOException(PRIVATE, first)
        first.initCause(second)
        val message = SshFailureMessages.describe(first)
        assertTrue(message.startsWith("SSH setup failed."))
        assertRedacted(message)
    }

    private fun wrapped(cause: Throwable) = IOException(PRIVATE, JSchException(PRIVATE, cause))

    private fun assertRedacted(message: String) {
        assertFalse(message.contains(PRIVATE))
        assertFalse(message.contains("\u001b"))
        assertFalse(message.contains("private.example"))
        assertFalse(message.contains("/private/"))
    }

    private companion object {
        const val PRIVATE = "password=do-not-display host=private.example /private/known_hosts \u001b[31m"
    }
}
