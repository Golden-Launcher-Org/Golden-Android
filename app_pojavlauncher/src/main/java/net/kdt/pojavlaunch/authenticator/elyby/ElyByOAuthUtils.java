package net.kdt.pojavlaunch.authenticator.elyby;

import org.apache.commons.codec.binary.Base64;
import org.apache.commons.codec.binary.Hex;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

public final class ElyByOAuthUtils {
    private static final SecureRandom RANDOM = new SecureRandom();

    private ElyByOAuthUtils() {}

    public static String createVerifier() {
        byte[] entropy = new byte[32];
        RANDOM.nextBytes(entropy);
        return Base64.encodeBase64URLSafeString(entropy);
    }

    public static String createState() {
        byte[] entropy = new byte[32];
        RANDOM.nextBytes(entropy);
        return Base64.encodeBase64URLSafeString(entropy);
    }

    public static String createChallenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.encodeBase64URLSafeString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    public static String accountKey(String profileId) {
        if (profileId == null || profileId.isEmpty()) {
            throw new IllegalArgumentException("Ely.by profile UUID is missing");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(profileId.getBytes(StandardCharsets.UTF_8));
            return "elyby_" + Hex.encodeHexString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
