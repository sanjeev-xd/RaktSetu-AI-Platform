package com.raktsetu.security;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AssistanceCredentials {
    private static final Base64.Encoder URL = Base64.getUrlEncoder().withoutPadding();
    private static final int NONCE_BYTES = 12;
    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec contactKey;
    private final Map<Integer, SecretKeySpec> trackingKeys;
    private final int currentVersion;

    public AssistanceCredentials(@Value("${app.assistance.contact-key:}") String contact,
            @Value("${app.assistance.tracking-keys:}") String tracking,
            @Value("${app.assistance.tracking-version:1}") int currentVersion,
            @Value("${app.jwt.secret:}") String jwt) {
        this.currentVersion = currentVersion;
        if (contact.isBlank() || tracking.isBlank()) {
            contactKey = null;
            trackingKeys = Map.of();
            return;
        }
        try {
            byte[] encryption = decodeKey(contact);
            byte[] signing = jwt.isBlank() ? new byte[0] : Base64.getDecoder().decode(jwt);
            if (MessageDigest.isEqual(encryption, signing)) throw new IllegalArgumentException();
            contactKey = new SecretKeySpec(encryption, "AES");
            var keys = new HashMap<Integer, SecretKeySpec>();
            for (String entry : tracking.split(",")) {
                String[] fields = entry.strip().split(":", 2);
                if (fields.length != 2) throw new IllegalArgumentException();
                int version = Integer.parseInt(fields[0]);
                byte[] key = decodeKey(fields[1]);
                var derivation = new SecretKeySpec(key, "HmacSHA256");
                if (version < 1 || MessageDigest.isEqual(key, encryption) || MessageDigest.isEqual(key, signing)
                        || keys.containsValue(derivation) || keys.putIfAbsent(version, derivation) != null) {
                    throw new IllegalArgumentException();
                }
            }
            if (!keys.containsKey(currentVersion)) throw new IllegalArgumentException();
            trackingKeys = Map.copyOf(keys);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Invalid public assistance cryptographic configuration");
        }
    }

    private static byte[] decodeKey(String value) {
        byte[] key = Base64.getDecoder().decode(value);
        if (key.length != 32) throw new IllegalArgumentException();
        return key;
    }

    public void requireConfigured() {
        if (contactKey == null) throw unavailable();
    }

    public int version() {
        requireConfigured();
        return currentVersion;
    }

    public String trackingToken(String idempotencyKey, int version) {
        return URL.encodeToString(mac("assistance-tracking:", idempotencyKey, version));
    }

    public String fingerprint(String idempotencyKey, String canonicalRequest, int version) {
        return URL.encodeToString(mac("assistance-payload:", idempotencyKey + ":" + canonicalRequest, version));
    }

    public static boolean isCredential(String value) {
        if (value == null || !value.matches("[A-Za-z0-9_-]{43}")) return false;
        return URL.encodeToString(Base64.getUrlDecoder().decode(value)).equals(value);
    }

    public static String digest(String value) {
        try {
            return URL.encodeToString(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException exception) {
            throw unavailable();
        }
    }

    public String encrypt(String contact, String scope) {
        requireConfigured();
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(nonce);
        try {
            byte[] cipher = cipher(Cipher.ENCRYPT_MODE, nonce, scope).doFinal(contact.getBytes(StandardCharsets.UTF_8));
            return URL.encodeToString(ByteBuffer.allocate(nonce.length + cipher.length).put(nonce).put(cipher).array());
        } catch (GeneralSecurityException exception) {
            throw unavailable();
        }
    }

    public String decrypt(String contact, String scope) {
        requireConfigured();
        try {
            var packed = ByteBuffer.wrap(Base64.getUrlDecoder().decode(contact));
            if (packed.remaining() < NONCE_BYTES + 16) throw unavailable();
            byte[] nonce = new byte[NONCE_BYTES];
            packed.get(nonce);
            byte[] ciphertext = new byte[packed.remaining()];
            packed.get(ciphertext);
            return new String(cipher(Cipher.DECRYPT_MODE, nonce, scope).doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw unavailable();
        }
    }

    private Cipher cipher(int mode, byte[] nonce, String scope) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, contactKey, new GCMParameterSpec(128, nonce));
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private byte[] mac(String domain, String value, int version) {
        SecretKeySpec key = trackingKeys.get(version);
        if (key == null) throw unavailable();
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return mac.doFinal((domain + value).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException exception) {
            throw unavailable();
        }
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Blood assistance is unavailable");
    }
}
