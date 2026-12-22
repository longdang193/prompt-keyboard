package io.promptkeyboard;

import org.json.*;
import java.util.*;

/** Immutable parsed snapshot, keyed by the exact persisted JSON (including edits from another screen). */
final class SnippetCatalog {
    static final class Snippet {
        final String id,title,category,body; final boolean favorite,action;
        private final String searchKey;
        Snippet(String id,String title,String category,String body,boolean favorite,boolean action){
            this.id=id;this.title=title;this.category=category;this.body=body;this.favorite=favorite;this.action=action;
            searchKey=(title+" "+category+" "+body).toLowerCase(Locale.ROOT);
        }
        // Callers normalize the query once, not once per row.
        boolean matchesNormalized(String query){return searchKey.contains(query);}
    }
    static final class Snapshot {
        final List<Snippet> entries,sorted;
        Snapshot(List<Snippet> values){
            entries=Collections.unmodifiableList(values);
            List<Snippet> copy=new ArrayList<>(values);
            copy.sort(Comparator.comparing((Snippet s)->!s.favorite).thenComparing(s->s.title.toLowerCase(Locale.ROOT)));
            sorted=Collections.unmodifiableList(copy);
        }
    }
    private String cachedRaw;
    private Snapshot cached;
    synchronized Snapshot read(String raw){
        if(cached!=null&&Objects.equals(cachedRaw,raw))return cached;
        ArrayList<Snippet> out=new ArrayList<>();
        if(raw==null){
            out.add(new Snippet("starter1","Friendly sign-off","Everyday","Vielen Dank und liebe Grüße!",true,false));
            out.add(new Snippet("starter2","Code review","Work","Review the code. Identify root causes, fix issues and test changes.",false,false));
            out.add(new Snippet("starter3","Professional tone","Work","Rewrite in a professional, concise tone. Keep the meaning.",false,true));
        }else{
            try{JSONArray a=new JSONArray(raw);for(int i=0;i<a.length();i++){JSONObject j=a.getJSONObject(i);
                out.add(new Snippet(j.getString("id"),j.getString("title"),j.optString("category"),j.getString("body"),j.optBoolean("favorite"),j.optBoolean("action")));}}
            catch(JSONException e){throw new IllegalStateException("Saved snippets could not be read.");}
        }
        Snapshot next=new Snapshot(out);
        cachedRaw=raw;cached=next;
        return next;
    }
    static String encode(List<Snippet> all){
        JSONArray a=new JSONArray();
        try{for(Snippet s:all){JSONObject j=new JSONObject();j.put("id",s.id);j.put("title",s.title);j.put("category",s.category);
            j.put("body",s.body);j.put("favorite",s.favorite);j.put("action",s.action);a.put(j);}return a.toString();}
        catch(JSONException e){throw new IllegalStateException("Could not save snippets.");}
    }
}
