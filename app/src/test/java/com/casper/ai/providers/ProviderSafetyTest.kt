package com.casper.ai.providers

import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject
import org.json.JSONArray
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.interfaces.RSAPublicKey
import java.util.Base64

class ProviderSafetyTest {
    @Test fun interruptedStreamIsNotSuccess() {
        val input = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}\n\n"
        assertTrue(runCatching { ResponseStream.read(input.reader().buffered()) }.isFailure)
    }
    @Test fun completedStreamReturnsText() {
        val input = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"hello\"}\n\ndata: {\"type\":\"response.completed\"}\n\n"
        assertEquals("hello", ResponseStream.read(input.reader().buffered()))
    }
    @Test fun lateLimitErrorDiscardsPartialText() {
        val input = "data: {\"type\":\"response.output_text.delta\",\"delta\":\"partial\"}\n\ndata: {\"type\":\"response.failed\"}\n\n"
        assertTrue(runCatching { ResponseStream.read(input.reader().buffered()) }.isFailure)
    }
    @Test fun credentialsAndCleartextAreRejected() {
        for(url in listOf("http://192.168.1.2:11434", "https://user:secret@host", "https://host?token=secret", "file:///etc/passwd", "http://127.0.0.1.evil.test")) {
            assertTrue(url, runCatching { EndpointPolicy.validate(url) }.isFailure)
        }
        EndpointPolicy.validate("https://my-pc.example.ts.net")
        EndpointPolicy.validate("http://127.0.0.1:11434")
    }
    @Test fun signedIdentityMustMatchAudienceNonceAndExpiry() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val public = pair.public as RSAPublicKey
        fun b(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val jwks = JSONObject().put("keys", JSONArray().put(JSONObject().put("kid", "test").put("kty", "RSA").put("n",b(public.modulus.toByteArray())).put("e",b(public.publicExponent.toByteArray()))))
        fun token(nonce: String = "nonce", audience: String = "client", expiry: Long = 2000): String {
            val header = b("{\"alg\":\"RS256\",\"kid\":\"test\"}".toByteArray())
            val payload = b(JSONObject().put("iss","https://auth.openai.com").put("sub","user").put("aud",audience).put("nonce",nonce).put("exp",expiry).toString().toByteArray())
            val input = "$header.$payload"
            val sig = Signature.getInstance("SHA256withRSA").apply { initSign(pair.private); update(input.toByteArray()) }.sign()
            return "$input.${b(sig)}"
        }
        assertEquals("user",IdTokenValidator.verify(token(),jwks,"client","nonce",1000).getString("sub"))
        for(t in listOf(token(nonce="wrong"),token(audience="other"),token(expiry=900))) assertTrue(runCatching { IdTokenValidator.verify(t,jwks,"client","nonce",1000) }.isFailure)
        val forged = token().split('.').toMutableList(); forged[1] = b("{\"sub\":\"attacker\"}".toByteArray())
        assertTrue(runCatching { IdTokenValidator.verify(forged.joinToString("."),jwks,"client","nonce",1000) }.isFailure)
    }
}
