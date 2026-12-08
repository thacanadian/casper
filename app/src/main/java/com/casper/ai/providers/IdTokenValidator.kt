package com.casper.ai.providers

import org.json.JSONObject
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

object IdTokenValidator {
    fun verify(token: String, jwks: JSONObject, clientId: String, nonce: String, now: Long = System.currentTimeMillis() / 1000): JSONObject {
        val parts = token.split('.')
        require(parts.size == 3) { "Invalid identity token." }
        val decoder = Base64.getUrlDecoder()
        val header = JSONObject(String(decoder.decode(parts[0]), Charsets.UTF_8))
        require(header.optString("alg") == "RS256") { "Unsupported identity signature." }
        val keys = jwks.getJSONArray("keys")
        val jwk = (0 until keys.length()).map { keys.getJSONObject(it) }.firstOrNull {
            it.optString("kid") == header.getString("kid") && it.optString("kty") == "RSA" && it.optString("use", "sig") == "sig"
        } ?: error("Identity signing key not found.")
        val key = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(BigInteger(1, decoder.decode(jwk.getString("n"))), BigInteger(1, decoder.decode(jwk.getString("e")))))
        val signature = Signature.getInstance("SHA256withRSA")
        signature.initVerify(key); signature.update("${parts[0]}.${parts[1]}".toByteArray(Charsets.US_ASCII))
        require(signature.verify(decoder.decode(parts[2]))) { "Identity signature failed." }
        val claims = JSONObject(String(decoder.decode(parts[1]), Charsets.UTF_8))
        val aud = claims.optJSONArray("aud")
        val audience = if(aud != null) (0 until aud.length()).map { aud.getString(it) } else listOf(claims.optString("aud"))
        require(claims.optString("iss") == "https://auth.openai.com" && clientId in audience) { "Identity issuer or audience mismatch." }
        if(audience.size > 1) require(claims.optString("azp") == clientId)
        require(claims.getLong("exp") > now && claims.optLong("iat", now) <= now + 60 && claims.optLong("nbf", 0) <= now + 60) { "Identity token expired or not yet valid." }
        require(claims.optString("nonce") == nonce && nonce.isNotBlank()) { "Identity nonce mismatch." }
        require(claims.optString("sub").isNotBlank()) { "Missing identity subject." }
        return claims
    }
}
