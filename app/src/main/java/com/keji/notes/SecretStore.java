package com.keji.notes;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

final class SecretStore {
    static synchronized String encrypt(String text)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        if(!store.containsAlias("keji_ai_key")){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder("keji_ai_key",KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());generator.generateKey();
        }
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,(SecretKey)store.getKey("keji_ai_key",null));
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    static String decrypt(String cipherText) {
        if(cipherText==null||cipherText.isEmpty()) return "";
        if(!cipherText.contains(":")) return "";
        try {
            String[] parts=cipherText.split(":");
            if(parts.length!=2) return "";
            byte[] iv=Base64.decode(parts[0],Base64.NO_WRAP);
            byte[] encrypted=Base64.decode(parts[1],Base64.NO_WRAP);
            KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
            if(!store.containsAlias("keji_ai_key")) return "";
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,(SecretKey)store.getKey("keji_ai_key",null),new javax.crypto.spec.GCMParameterSpec(128,iv));
            return new String(cipher.doFinal(encrypted),java.nio.charset.StandardCharsets.UTF_8);
        } catch(Exception e) {
            return "";
        }
    }
}
