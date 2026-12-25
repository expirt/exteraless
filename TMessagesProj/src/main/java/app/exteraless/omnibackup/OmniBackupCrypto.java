package app.exteraless.omnibackup;

import com.google.crypto.tink.StreamingAead;
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * Standard password-based streaming encryption for Omni-Backup using
 * Google Tink Streaming AEAD (AesGcmHkdfStreaming) + PBKDF2-HMAC-SHA256.
 * No custom chunking or nonce math.
 */
public final class OmniBackupCrypto {

    private static final byte[] MAGIC = new byte[]{'O', 'M', 'N', 'I', 'B', 'K', '1', 0};
    private static final int FORMAT_VERSION = 1;
    private static final int KDF_PBKDF2_SHA256 = 1;
    private static final int DEFAULT_ITERATIONS = 600_000;
    private static final int SALT_BYTES = 32;
    private static final int KEY_BYTES = 32;
    private static final int SEGMENT_BYTES = 1024 * 1024; // 1 MiB Tink segment

    private static final SecureRandom RNG = new SecureRandom();

    private OmniBackupCrypto() {}

    public static OutputStream wrapEncrypting(OutputStream rawOut, char[] password)
            throws IOException, GeneralSecurityException {
        if (password == null || password.length < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters");
        }
        byte[] salt = new byte[SALT_BYTES];
        RNG.nextBytes(salt);

        byte[] header = buildHeader(FORMAT_VERSION, KDF_PBKDF2_SHA256, DEFAULT_ITERATIONS, salt, SEGMENT_BYTES);
        rawOut.write(header);

        byte[] ikm = deriveKey(password, salt, DEFAULT_ITERATIONS, KEY_BYTES);
        try {
            StreamingAead aead = new AesGcmHkdfStreaming(
                    ikm,
                    "HmacSha256",
                    KEY_BYTES,
                    SEGMENT_BYTES,
                    0
            );
            return aead.newEncryptingStream(rawOut, header);
        } finally {
            Arrays.fill(ikm, (byte) 0);
        }
    }

    public static InputStream wrapDecrypting(InputStream rawIn, char[] password)
            throws IOException, GeneralSecurityException {
        if (password == null || password.length == 0) {
            throw new IllegalArgumentException("Password is required");
        }
        DataInputStream dis = new DataInputStream(rawIn);
        byte[] magic = new byte[MAGIC.length];
        dis.readFully(magic);
        if (!Arrays.equals(magic, MAGIC)) {
            throw new IOException("Not a valid Omni-Backup file");
        }
        int version = dis.readUnsignedShort();
        if (version != FORMAT_VERSION) {
            throw new IOException("Unsupported Omni-Backup version: " + version);
        }
        int kdfId = dis.readUnsignedByte();
        if (kdfId != KDF_PBKDF2_SHA256) {
            throw new IOException("Unsupported KDF: " + kdfId);
        }
        int iterations = dis.readInt();
        if (iterations < 100_000 || iterations > 5_000_000) {
            throw new IOException("Invalid KDF iteration count");
        }
        int saltLen = dis.readUnsignedByte();
        if (saltLen < 16 || saltLen > 64) {
            throw new IOException("Invalid salt length");
        }
        byte[] salt = new byte[saltLen];
        dis.readFully(salt);
        int segmentSize = dis.readInt();
        if (segmentSize < 4096 || segmentSize > 16 * 1024 * 1024) {
            throw new IOException("Invalid segment size");
        }

        byte[] header = buildHeader(version, kdfId, iterations, salt, segmentSize);
        byte[] ikm = deriveKey(password, salt, iterations, KEY_BYTES);
        try {
            StreamingAead aead = new AesGcmHkdfStreaming(
                    ikm,
                    "HmacSha256",
                    KEY_BYTES,
                    segmentSize,
                    0
            );
            return aead.newDecryptingStream(dis, header);
        } finally {
            Arrays.fill(ikm, (byte) 0);
        }
    }

    private static byte[] buildHeader(int version, int kdfId, int iterations, byte[] salt, int segmentSize) {
        ByteBuffer buf = ByteBuffer.allocate(MAGIC.length + 2 + 1 + 4 + 1 + salt.length + 4);
        buf.put(MAGIC);
        buf.putShort((short) version);
        buf.put((byte) kdfId);
        buf.putInt(iterations);
        buf.put((byte) salt.length);
        buf.put(salt);
        buf.putInt(segmentSize);
        return buf.array();
    }

    private static byte[] deriveKey(char[] password, byte[] salt, int iterations, int keyBytes)
            throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, keyBytes * 8);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }
}
