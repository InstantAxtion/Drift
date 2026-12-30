package app.drift.player;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** A user-supplied, fine-grained read token encrypted only on this installation. */
final class UpdateAccess {
    private static final String ID="Drift.privateUpdates";
    private static KeyStore store() throws GeneralSecurityException,IOException {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        return store;
    }
    static String protect(String value) throws GeneralSecurityException,IOException {
        SecretKey key=(SecretKey)store().getKey(ID,null);
        if(key==null){
            KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ID,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key=generator.generateKey();
        }
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key);
        return Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+"."
                +Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    static String read(String encrypted) throws GeneralSecurityException,IOException {
        String[] fields=encrypted.split("\\.");
        if(fields.length!=2)throw new GeneralSecurityException();
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,store().getKey(ID,null),
                new GCMParameterSpec(128,Base64.decode(fields[0],Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(fields[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    static void clear(){
        try {store().deleteEntry(ID);} catch(GeneralSecurityException|IOException ignored){}
    }
}
