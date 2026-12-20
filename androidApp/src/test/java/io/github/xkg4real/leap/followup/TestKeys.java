package io.github.xkg4real.leap.followup;

import android.security.keystore.KeyGenParameterSpec;

import java.io.InputStream;
import java.io.OutputStream;
import java.security.Key;
import java.security.KeyStoreSpi;
import java.security.NoSuchAlgorithmException;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.spec.AlgorithmParameterSpec;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import javax.crypto.KeyGenerator;
import javax.crypto.KeyGeneratorSpi;
import javax.crypto.SecretKey;

/**
 * JVM 단위 시험에 한해서 기기 키 보관소를 메모리로 대체한다.
 * AES/GCM 암호화와 인증은 JVM의 원래 구현을 사용한다.
 */
public final class TestKeys extends Provider {
    private static final String NAME = "AndroidKeyStore";
    private static final Map<String, Key> keys = new HashMap<>();

    public static void register() {
        if (Security.addProvider(new TestKeys()) == -1) throw new IllegalStateException();
    }

    public static void unregister() {
        if (Security.getProvider(NAME) instanceof TestKeys) Security.removeProvider(NAME);
        keys.clear();
    }

    private TestKeys() {
        super(NAME, 1.0d, "JVM test key storage");
        put("KeyStore." + NAME, Keys.class.getName());
        put("KeyGenerator.AES", Generator.class.getName());
    }

    public static class Generator extends KeyGeneratorSpi {
        private KeyGenParameterSpec spec;

        @Override protected void engineInit(SecureRandom random) { throw new UnsupportedOperationException(); }
        @Override protected void engineInit(int size, SecureRandom random) { throw new UnsupportedOperationException(); }

        @Override protected void engineInit(AlgorithmParameterSpec params, SecureRandom random) {
            spec = (KeyGenParameterSpec) params;
        }

        @Override protected SecretKey engineGenerateKey() {
            try {
                KeyGenerator generator = KeyGenerator.getInstance("AES");
                generator.init(spec.getKeySize());
                SecretKey key = generator.generateKey();
                keys.put(spec.getKeystoreAlias(), key);
                return key;
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    public static class Keys extends KeyStoreSpi {
        @Override public Key engineGetKey(String alias, char[] pass) { return keys.get(alias); }
        @Override public void engineDeleteEntry(String alias) { keys.remove(alias); }
        @Override public Enumeration<String> engineAliases() { return Collections.enumeration(keys.keySet()); }
        @Override public boolean engineContainsAlias(String alias) { return keys.containsKey(alias); }
        @Override public int engineSize() { return keys.size(); }
        @Override public boolean engineIsKeyEntry(String alias) { return keys.containsKey(alias); }
        @Override public void engineLoad(InputStream in, char[] pass) {}
        @Override public Certificate[] engineGetCertificateChain(String alias) { return null; }
        @Override public Certificate engineGetCertificate(String alias) { return null; }
        @Override public Date engineGetCreationDate(String alias) { return null; }
        @Override public boolean engineIsCertificateEntry(String alias) { return false; }
        @Override public String engineGetCertificateAlias(Certificate cert) { return null; }

        @Override public void engineStore(OutputStream out, char[] pass) { throw new UnsupportedOperationException(); }

        @Override public void engineSetKeyEntry(String alias, Key key, char[] pass, Certificate[] chain) {
            throw new UnsupportedOperationException();
        }

        @Override public void engineSetKeyEntry(String alias, byte[] key, Certificate[] chain) {
            throw new UnsupportedOperationException();
        }

        @Override public void engineSetCertificateEntry(String alias, Certificate cert) {
            throw new UnsupportedOperationException();
        }
    }
}
