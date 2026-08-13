package com.example.taskflow.github.application;

import io.jsonwebtoken.Jwts;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Signs the GitHub App JWT (RS256) used to mint installation tokens.
 *
 * <p>GitHub publishes the app private key as a PEM ("BEGIN RSA PRIVATE KEY", PKCS#1),
 * which Java cannot load directly — the PKCS#1 body is wrapped into a PKCS#8
 * {@code PrivateKeyInfo} structure here. PKCS#8 PEMs ("BEGIN PRIVATE KEY") are used as-is.
 */
@Component
public class GithubAppJwtService {

    private static final Logger log = LoggerFactory.getLogger(GithubAppJwtService.class);

    private final GithubProperties properties;
    private volatile PrivateKey cachedKey;

    public GithubAppJwtService(GithubProperties properties) {
        this.properties = properties;
    }

    /**
     * Returns a freshly signed app JWT valid for ~9 minutes (GitHub's 10-minute cap).
     * Callers should cache it; signing is cheap so caching is optional.
     */
    public String createAppJwt() {
        Long appId = properties.appId();
        if (appId == null) {
            throw new GithubException("GitHub App is not configured (missing app id)");
        }
        Instant now = Instant.now();
        return Jwts.builder()
                .issuer(String.valueOf(appId))
                .issuedAt(Date.from(now.minusSeconds(60))) // clock skew tolerance
                .expiration(Date.from(now.plusSeconds(9 * 60)))
                .signWith(loadPrivateKey(), Jwts.SIG.RS256)
                .compact();
    }

    private PrivateKey loadPrivateKey() {
        if (cachedKey != null) {
            return cachedKey;
        }
        String pem = properties.resolvePrivateKey()
                .orElseThrow(() -> new GithubException("GitHub App private key is not configured"));
        try {
            String pemText = pem.trim();
            log.info("Original PEM string length: {}", pemText.length());
            if (!pemText.contains("-----BEGIN")) {
                byte[] decodedBytes = Base64.getDecoder().decode(pemText);
                pemText = new String(decodedBytes, StandardCharsets.UTF_8);
                log.info("Decoded Base64 PEM length: {}", pemText.length());
            }
            boolean isPkcs1 = pemText.contains("BEGIN RSA PRIVATE KEY");
            log.info("Key format is PKCS#1: {}", isPkcs1);
            String cleaned = pemText
                    .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                    .replace("-----END RSA PRIVATE KEY-----", "")
                    .replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "")
                    .replaceAll("\\s", "");
            byte[] der = Base64.getDecoder().decode(cleaned);

            if (isPkcs1) {
                der = wrapPkcs1InPkcs8(der);
            }

            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(der);
            cachedKey = KeyFactory.getInstance("RSA").generatePrivate(spec);
            log.info("Successfully loaded GitHub App RSA private key!");
            return cachedKey;
        } catch (Exception e) {
            log.error("Failed to load GitHub App private key details: ", e);
            throw new GithubException("Failed to load GitHub App private key: " + e.getMessage(), e);
        }
    }

    /**
     * Wraps a PKCS#1 RSAPrivateKey DER into a PKCS#8 PrivateKeyInfo:
     * SEQUENCE { INTEGER 0, SEQUENCE { OID rsaEncryption, NULL }, OCTET STRING <pkcs1> }
     */
    private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1) {
        byte[] rsaOid = new byte[] {0x30, 0x0d, 0x06, 0x09, 0x2a, (byte) 0x86, 0x48, (byte) 0x86,
                (byte) 0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
        byte[] version = new byte[] {0x02, 0x01, 0x00};
        byte[] algId = rsaOid; // rsaOid is already a full AlgorithmIdentifier SEQUENCE { OID rsaEncryption, NULL }
        byte[] octetString = concat(new byte[] {0x04}, encodeLength(pkcs1.length), pkcs1);
        byte[] inner = concat(version, algId, octetString);
        return concat(new byte[] {0x30}, encodeLength(inner.length), inner);
    }

    private static byte[] encodeLength(int len) {
        if (len < 0x80) {
            return new byte[] {(byte) len};
        }
        int bytes = 1;
        int tmp = len;
        while ((tmp >>= 8) > 0) {
            bytes++;
        }
        byte[] result = new byte[1 + bytes];
        result[0] = (byte) (0x80 | bytes);
        for (int i = 0; i < bytes; i++) {
            result[1 + i] = (byte) (len >>> (8 * (bytes - 1 - i)));
        }
        return result;
    }

    private static byte[] concat(byte[]... arrays) {
        int total = 0;
        for (byte[] a : arrays) {
            total += a.length;
        }
        byte[] out = new byte[total];
        int offset = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, out, offset, a.length);
            offset += a.length;
        }
        return out;
    }

    @SuppressWarnings("unused")
    private static String asHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
