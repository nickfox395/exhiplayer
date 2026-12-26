package com.exhiplayer.app;

import android.content.Context;
import android.os.Build;
import android.security.KeyPairGeneratorSpec;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import androidx.annotation.RequiresApi;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.util.Calendar;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.security.auth.x500.X500Principal;

final class PasswordProtection {
    private static final String STORE = "AndroidKeyStore";
    private static final String AES_ALIAS = "exhiplayer.ftp.password";
    private static final String RSA_ALIAS = "exhiplayer.ftp.password.legacy";
    private static final String AES_GCM = "AES/GCM/NoPadding";
    private static final String RSA_WRAP = "RSA/ECB/PKCS1Padding";
    private final Context context;

    PasswordProtection(Context context) {
        this.context = context.getApplicationContext();
    }

    String encrypt(String password) throws GeneralSecurityException, IOException {
        KeyStore store = openStore();
        SecretKey key;
        String prefix = "";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            key = aesKey(store);
        } else {
            // Android 5 can store RSA keys in the keystore. Wrap a fresh AES key for each password.
            KeyGenerator generator = KeyGenerator.getInstance("AES");
            generator.init(128);
            key = generator.generateKey();
            if (!store.containsAlias(RSA_ALIAS)) createLegacyKeyPair();
            Cipher wrap = Cipher.getInstance(RSA_WRAP);
            wrap.init(Cipher.ENCRYPT_MODE, store.getCertificate(RSA_ALIAS).getPublicKey());
            prefix = encode(wrap.doFinal(key.getEncoded())) + ":";
        }
        Cipher cipher = Cipher.getInstance(AES_GCM);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        return prefix + encode(cipher.getIV()) + ":"
                + encode(cipher.doFinal(password.getBytes(StandardCharsets.UTF_8)));
    }

    String decrypt(String encrypted) throws GeneralSecurityException, IOException {
        KeyStore store = openStore();
        String[] parts = encrypted.split(":", -1);
        SecretKey key;
        int ivIndex;
        if (parts.length == 3) {
            Cipher unwrap = Cipher.getInstance(RSA_WRAP);
            unwrap.init(Cipher.DECRYPT_MODE, store.getKey(RSA_ALIAS, null));
            key = new SecretKeySpec(unwrap.doFinal(decode(parts[0])), "AES");
            ivIndex = 1;
        } else if (parts.length == 2) {
            key = (SecretKey) store.getKey(AES_ALIAS, null);
            ivIndex = 0;
        } else {
            throw new GeneralSecurityException("Invalid encrypted password");
        }
        Cipher cipher = Cipher.getInstance(AES_GCM);
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, decode(parts[ivIndex])));
        return new String(cipher.doFinal(decode(parts[ivIndex + 1])), StandardCharsets.UTF_8);
    }

    private static KeyStore openStore() throws GeneralSecurityException, IOException {
        KeyStore store = KeyStore.getInstance(STORE);
        store.load(null);
        return store;
    }

    @RequiresApi(Build.VERSION_CODES.M)
    private static SecretKey aesKey(KeyStore store) throws GeneralSecurityException {
        SecretKey key = (SecretKey) store.getKey(AES_ALIAS, null);
        if (key != null) return key;
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, STORE);
        generator.init(new KeyGenParameterSpec.Builder(AES_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return generator.generateKey();
    }

    @SuppressWarnings("deprecation")
    private void createLegacyKeyPair() throws GeneralSecurityException {
        Calendar start = Calendar.getInstance();
        Calendar end = (Calendar) start.clone();
        end.add(Calendar.YEAR, 30);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA", STORE);
        generator.initialize(new KeyPairGeneratorSpec.Builder(context)
                .setAlias(RSA_ALIAS)
                .setSubject(new X500Principal("CN=ExhiPlayer"))
                .setSerialNumber(BigInteger.ONE)
                .setStartDate(start.getTime())
                .setEndDate(end.getTime())
                .setKeySize(2048)
                .build());
        generator.generateKeyPair();
    }

    private static String encode(byte[] data) {
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    private static byte[] decode(String data) {
        return Base64.decode(data, Base64.NO_WRAP);
    }
}
