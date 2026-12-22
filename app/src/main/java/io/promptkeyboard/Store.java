package io.promptkeyboard;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import org.json.*;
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
    Core.Provider active() {try{return Core.Provider.valueOf(p.getString("active","OPENAI"));}catch(Exception e){return Core.Provider.OPENAI;}}
    String endpoint(Core.Provider v){return p.getString(v.name()+".endpoint",v.endpoint);}
    String model(Core.Provider v){return v.modelForUse(p.getString(v.name()+".model",v.model));}
    Core.Config config() throws Exception {Core.Provider v=active();return new Core.Config(v,endpoint(v),model(v),key(v));}
    void save(Core.Config c)throws Exception {
        String prefix=c.provider.name()+".";
        if(!p.edit().putString(prefix+"secret",encrypt(c.key)).putString(prefix+"endpoint",c.endpoint)
            .putString(prefix+"model",c.model).putString("active",c.provider.name()).commit())throw new Exception("Could not save");
    }
    void clearKey(Core.Provider v){p.edit().remove(v.name()+".secret").apply();}
    static final class Snippet {
        final String id,title,category,body; final boolean favorite,action;
        Snippet(String id,String title,String category,String body,boolean favorite,boolean action){
            this.id=id;this.title=title;this.category=category;this.body=body;this.favorite=favorite;this.action=action;
        }
        boolean matches(String q){return (title+" "+category+" "+body).toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT));}
    }
    List<Snippet> snippets(){
        ArrayList<Snippet> out=new ArrayList<>();
        String raw=p.getString("snippets",null);
        if(raw==null){
            out.add(new Snippet("starter1","Friendly sign-off","Everyday","Vielen Dank und liebe Grüße!",true,false));
            out.add(new Snippet("starter2","Code review","Work","Review the code. Identify root causes, fix issues and test changes.",false,false));
            out.add(new Snippet("starter3","Professional tone","Work","Rewrite in a professional, concise tone. Keep the meaning.",false,true));
            return out;
        }
        try{JSONArray a=new JSONArray(raw);for(int i=0;i<a.length();i++){JSONObject j=a.getJSONObject(i);
            out.add(new Snippet(j.getString("id"),j.getString("title"),j.optString("category"),j.getString("body"),j.optBoolean("favorite"),j.optBoolean("action")));}}
        catch(JSONException e){throw new IllegalStateException("Saved snippets could not be read.");}
        return out;
    }
    void saveSnippet(Snippet s){List<Snippet> all=snippets();all.removeIf(x->x.id.equals(s.id));all.add(s);write(all);}
    void deleteSnippet(String id){List<Snippet> all=snippets();all.removeIf(x->x.id.equals(id));write(all);}
    private void write(List<Snippet> all){
        JSONArray a=new JSONArray();
        try{for(Snippet s:all){JSONObject j=new JSONObject();j.put("id",s.id);j.put("title",s.title);j.put("category",s.category);
            j.put("body",s.body);j.put("favorite",s.favorite);j.put("action",s.action);a.put(j);}if(!p.edit().putString("snippets",a.toString()).commit())throw new IllegalStateException("Could not save snippets.");}
        catch(JSONException e){throw new IllegalStateException("Could not save snippets.");}
    }
}
