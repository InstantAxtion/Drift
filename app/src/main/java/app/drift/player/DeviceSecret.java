package app.drift.player;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** Installation-specific storage for the existing GitHub update key. */
final class DeviceSecret {
    static final DeviceSecret UPDATES=new DeviceSecret("Drift.privateUpdates");
    static void clearLegacyPlaybackKey(){
        new DeviceSecret("Drift.torbox").clear();
    }
    private final String alias;
    private DeviceSecret(String alias){this.alias=alias;}
    private static KeyStore store() throws GeneralSecurityException,IOException {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }
    String protect(String value) throws GeneralSecurityException,IOException {
        SecretKey key=(SecretKey)store().getKey(alias,null);
        if(key==null){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key=generator.generateKey();
        }
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+"."
                +Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    String read(String encrypted) throws GeneralSecurityException,IOException {
        String[] fields=encrypted.split("\\.");
        if(fields.length!=2)throw new GeneralSecurityException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,store().getKey(alias,null),
                new GCMParameterSpec(128,Base64.decode(fields[0],Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(fields[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    void clear(){
        try {store().deleteEntry(alias);} catch(GeneralSecurityException|IOException ignored){}
    }
}
