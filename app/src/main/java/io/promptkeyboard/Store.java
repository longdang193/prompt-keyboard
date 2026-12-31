package io.promptkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.util.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;

final class Store {
    private static final String ALIAS="prompt-keyboard-provider-key-v1";
    final SharedPreferences p;
    Store(Context context){p=context.getSharedPreferences("prompt_keyboard",Context.MODE_PRIVATE);}
    private static synchronized SecretKey storageKey() throws Exception {
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        java.security.Key existing=ks.getKey(ALIAS,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return g.generateKey();
    }
    private static String encrypt(String key) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,storageKey());
        return Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(c.doFinal(key.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }
    String key(Core.Provider provider) throws Exception {
        String data=p.getString(provider.name()+".secret",null);
        if(data==null)return "";
        String[] parts=data.split(":",2);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,storageKey(),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        return new String(c.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    Appearance.Mode appearance(){return Appearance.Mode.fromSaved(p.getString("appearance","SYSTEM"));}
    void saveAppearance(Appearance.Mode mode){p.edit().putString("appearance",mode.name()).apply();}
    Core.Provider active() {try{return Core.Provider.valueOf(p.getString("active","OPENAI"));}catch(Exception e){return Core.Provider.OPENAI;}}
    String endpoint(Core.Provider v){return p.getString(v.name()+".endpoint",v.endpoint);}
    String model(Core.Provider v){return v.modelForUse(p.getString(v.name()+".model",v.model));}
    Core.Reasoning reasoning(Core.Provider v){return v==Core.Provider.DEEPSEEK
        ?Core.Reasoning.fromSaved(p.getString(v.name()+".reasoning",null)):Core.Reasoning.NONE;}
    Core.Config config() throws Exception {Core.Provider v=active();return new Core.Config(v,endpoint(v),model(v),key(v),reasoning(v));}
    void save(Core.Config c)throws Exception {
        String prefix=c.provider.name()+".";
        SharedPreferences.Editor update=p.edit().putString(prefix+"secret",encrypt(c.key)).putString(prefix+"endpoint",c.endpoint)
            .putString(prefix+"model",c.model).putString("active",c.provider.name());
        if(c.provider==Core.Provider.DEEPSEEK)update.putString(prefix+"reasoning",c.reasoning.effort);
        if(!update.commit())throw new Exception("Could not save");
    }
    void clearKey(Core.Provider v){p.edit().remove(v.name()+".secret").apply();}
    private final SnippetCatalog catalog=new SnippetCatalog();
    List<SnippetCatalog.Snippet> snippets(){return catalog.read(p.getString("snippets",null)).entries;}
    List<SnippetCatalog.Snippet> sortedSnippets(){return catalog.read(p.getString("snippets",null)).sorted;}
    void saveSnippet(SnippetCatalog.Snippet s){
        List<SnippetCatalog.Snippet> all=new ArrayList<>(snippets());all.removeIf(x->x.id.equals(s.id));all.add(s);write(all);
    }
    void deleteSnippet(String id){
        List<SnippetCatalog.Snippet> all=new ArrayList<>(snippets());all.removeIf(x->x.id.equals(id));write(all);
    }
    private void write(List<SnippetCatalog.Snippet> all){
        if(!p.edit().putString("snippets",SnippetCatalog.encode(all)).commit())throw new IllegalStateException("Could not save snippets.");
    }
}
