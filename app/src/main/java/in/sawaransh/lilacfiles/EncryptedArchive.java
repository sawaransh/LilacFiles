package in.sawaransh.lilacfiles;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/**
 * Pure-Java AES-256-GCM + PBKDF2WithHmacSHA256 encrypted archive (.lzip).
 * Wraps a standard ZIP payload with authenticated encryption and zero external dependencies.
 */
final class EncryptedArchive {
  static final byte[] MAGIC = "LILACENC1".getBytes(StandardCharsets.US_ASCII);
  static final int SALT_LEN = 16;
  static final int IV_LEN = 12;
  static final int ITERATIONS = 120_000;
  static final int KEY_BITS = 256;
  static final int TAG_BITS = 128;

  static boolean isEncrypted(File f) {
    return f.getName().toLowerCase(Locale.ROOT).endsWith(".lzip");
  }

  static void create(List<File> sources, File dest, char[] password) throws Exception {
    Disk.check(password != null && password.length > 0, "Enter a password");
    Disk.safe(dest);
    Disk.check(dest.createNewFile(), "Name already taken");
    File tempZip = File.createTempFile("lilac-enc-", ".zip", dest.getParentFile());
    tempZip.delete();
    try {
      Disk.zip(sources, tempZip);
      byte[] salt = new byte[SALT_LEN];
      byte[] iv = new byte[IV_LEN];
      SecureRandom rng = new SecureRandom();
      rng.nextBytes(salt);
      rng.nextBytes(iv);

      SecretKey key = deriveKey(password, salt);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));

      try (OutputStream raw = new BufferedOutputStream(new FileOutputStream(dest))) {
        raw.write(MAGIC);
        raw.write(salt);
        raw.write(iv);
        try (CipherOutputStream cos = new CipherOutputStream(raw, cipher);
            InputStream in = new BufferedInputStream(new FileInputStream(tempZip))) {
          byte[] buf = new byte[65536];
          int n;
          while ((n = in.read(buf)) != -1) {
            Disk.checkpoint(n);
            cos.write(buf, 0, n);
          }
        }
      }
    } catch (Exception e) {
      dest.delete();
      throw e;
    } finally {
      tempZip.delete();
    }
  }

  static void extractAll(File archive, File destDir, char[] password) throws Exception {
    Disk.check(password != null && password.length > 0, "Enter a password");
    File tempZip = File.createTempFile("lilac-dec-", ".zip", destDir.getParentFile());
    try {
      try (InputStream raw = new BufferedInputStream(new FileInputStream(archive))) {
        byte[] magic = new byte[MAGIC.length];
        Disk.check(readFully(raw, magic) == MAGIC.length && Arrays.equals(magic, MAGIC), "Not a valid Lilac encrypted archive");
        byte[] salt = new byte[SALT_LEN];
        byte[] iv = new byte[IV_LEN];
        Disk.check(readFully(raw, salt) == SALT_LEN && readFully(raw, iv) == IV_LEN, "Corrupted archive header");

        SecretKey key = deriveKey(password, salt);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));

        try (CipherInputStream cis = new CipherInputStream(raw, cipher);
            OutputStream out = new BufferedOutputStream(new FileOutputStream(tempZip))) {
          byte[] buf = new byte[65536];
          int n;
          while ((n = cis.read(buf)) != -1) {
            Disk.checkpoint(n);
            out.write(buf, 0, n);
          }
        } catch (IOException e) {
          throw new IOException("Wrong password or corrupted archive");
        }
      }
      Disk.unpack(tempZip, destDir);
    } finally {
      tempZip.delete();
    }
  }

  private static SecretKey deriveKey(char[] password, byte[] salt) throws Exception {
    SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
    PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
    try {
      byte[] encoded = skf.generateSecret(spec).getEncoded();
      return new SecretKeySpec(encoded, "AES");
    } finally {
      spec.clearPassword();
    }
  }

  private static int readFully(InputStream in, byte[] buf) throws IOException {
    int total = 0;
    while (total < buf.length) {
      int n = in.read(buf, total, buf.length - total);
      if (n == -1) break;
      total += n;
    }
    return total;
  }
}
