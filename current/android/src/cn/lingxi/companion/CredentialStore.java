package cn.lingxi.companion;
import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import android.util.AtomicFile;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.io.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Encrypted device-local credentials; broken ROM keystores use an app-private AES key. */
final class CredentialStore {
    private final SharedPreferences preferences;
    private final File localKey;
    private static final Object LOCK=new Object();
    private static final String ALIAS="lingxi-device-credentials-v1";
    CredentialStore(Context context){preferences=context.getSharedPreferences("lingxi-credentials",0);localKey=new File(context.getNoBackupFilesDir(),"credential-aes-v1.key");}
    private SecretKey hardwareKey(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        java.security.Key existing=store.getKey(ALIAS,null);if(existing instanceof SecretKey)return (SecretKey)existing;
        if(!create||existing!=null)throw new java.security.InvalidKeyException("AES key unavailable");
        if(store.containsAlias(ALIAS))store.deleteEntry(ALIAS);
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    private SecretKey privateKey(boolean create)throws Exception{
        AtomicFile file=new AtomicFile(localKey);byte[] key=new byte[32];
        if(localKey.isFile()){
            try(InputStream in=file.openRead()){int at=0,n;while(at<key.length&&(n=in.read(key,at,key.length-at))>0)at+=n;if(at!=32||in.read()!=-1)throw new IOException("Local credential key invalid");}
        }else{
            if(!create)throw new IOException("Local credential key missing");
            new SecureRandom().nextBytes(key);FileOutputStream out=null;
            try{out=file.startWrite();out.write(key);file.finishWrite(out);}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
            localKey.setReadable(false,false);localKey.setWritable(false,false);localKey.setReadable(true,true);localKey.setWritable(true,true);
        }
        return new SecretKeySpec(key,"AES");
    }
    void put(String name,String value)throws Exception{synchronized(LOCK){
        if(value==null||value.isEmpty()){if(!preferences.edit().remove(name).commit())throw new IOException("Credential removal failed");return;}
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");String prefix="ks1";
        try{
            if(preferences.getBoolean("private-key-required",false))throw new java.security.InvalidKeyException("ROM keystore unavailable");
            cipher.init(Cipher.ENCRYPT_MODE,hardwareKey(true));
        }catch(Exception unavailable){
            prefix="sw1";preferences.edit().putBoolean("private-key-required",true).commit();byte[] iv=new byte[12];new SecureRandom().nextBytes(iv);
            cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,privateKey(true),new GCMParameterSpec(128,iv));
        }
        String encoded=prefix+":"+Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!preferences.edit().putString(name,encoded).commit())throw new IOException("Credential save failed");
    }}
    String mode(String name){synchronized(LOCK){String value=preferences.getString(name,"");return value.isEmpty()?"none":value.startsWith("sw1:")?"app-private":"android-keystore";}}
    String get(String name){synchronized(LOCK){try{
        String value=preferences.getString(name,"");if(value.isEmpty())return "";String[] parts=value.split(":",3);boolean modern=parts.length==3;
        String iv=modern?parts[1]:parts[0],data=modern?parts[2]:parts[1];SecretKey key=modern&&parts[0].equals("sw1")?privateKey(false):hardwareKey(false);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,Base64.decode(iv,Base64.NO_WRAP)));
        return new String(cipher.doFinal(Base64.decode(data,Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }catch(Exception error){return "";}}}
}
