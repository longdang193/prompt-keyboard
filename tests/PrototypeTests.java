package io.promptkeyboard;

import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

public class PrototypeTests {
    private static int passed=0;
    private static void check(boolean v,String name){if(!v)throw new AssertionError(name);passed++;System.out.println("PASS "+name);}
    private static void reject(Runnable r,String name){try{r.run();throw new AssertionError(name);}catch(IllegalArgumentException ex){check(true,name);}}
    private static void badResponse(Core.Provider p,String response,String name){try{AiClient.parse(p,response);throw new AssertionError(name);}catch(Exception ex){check(true,name);}}
    static class FakeConnection extends HttpsURLConnection {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        int responseCode=200; String response="{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":\"Corrected draft\"}}]}";
        volatile boolean disconnected=false; volatile boolean requested=false;
        FakeConnection(URL u){super(u);}
        volatile boolean stall=false;
        @Override public OutputStream getOutputStream(){requested=true;return body;}
        @Override public int getResponseCode(){return responseCode;}
        @Override public InputStream getInputStream(){
            if(!stall)return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));
            return new InputStream(){public int read()throws IOException{
                while(!disconnected){try{Thread.sleep(10);}catch(InterruptedException e){throw new IOException(e);}}
                throw new IOException("disconnected");}};
        }
        @Override public void disconnect(){disconnected=true;}
        @Override public boolean usingProxy(){return false;}
        @Override public void connect(){}
        @Override public String getCipherSuite(){return "test";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
    static volatile FakeConnection fake;static int nextStatus=200;static String nextResponse=null;static boolean nextStall=false;
    static final class VirtualTime {
        long millis;
        final java.util.List<Long> delays=new java.util.ArrayList<>();
        long nanos(){return millis*1_000_000L;}
        void sleep(long duration){delays.add(duration);millis+=duration;}
    }
    static void extractedDraftTests(){
        String draft="Rewrite this synthetic draft";
        int n=draft.length();
        Core.Draft nativeDraft=Core.Draft.fromExtracted(draft,0,-1,-1,n,n);
        check(nativeDraft!=null&&nativeDraft.corroboratedBy(draft,"",null),"native full extract at end");
        // Chromium ThreadedInputConnection.convertToExtractedText returns partialStartOffset=-1
        // and partialEndOffset=text.length(), even for an initial full-text read.
        Core.Draft webDraft=Core.Draft.fromExtracted(draft,0,-1,n,n,n);
        check(webDraft!=null&&webDraft.corroboratedBy(draft,"",null)&&webDraft.matches(nativeDraft),
            "Chromium full extract with nonnegative partialEndOffset");
        Core.Draft caret=Core.Draft.fromExtracted(draft,0,-1,n,8,8);
        check(caret!=null&&caret.corroboratedBy(draft.substring(0,8),draft.substring(8),null)
            &&caret.source().equals(draft)&&caret.replaceStart()==0&&caret.replaceEnd()==n,
            "web editor caret in middle still captures entire draft");
        Core.Draft selection=Core.Draft.fromExtracted(draft,0,-1,n,12,8);
        check(selection!=null&&selection.corroboratedBy(draft.substring(0,8),draft.substring(12),draft.substring(8,12))
            &&selection.replaceStart()==8&&selection.replaceEnd()==12,"reversed selection uses only selected range");
        Core.Draft fullSelection=Core.Draft.fromExtracted(draft,0,-1,n,n,0);
        check(fullSelection!=null&&fullSelection.corroboratedBy("","",draft)&&fullSelection.source().equals(draft),
            "replacement reselects and verifies complete web draft");
        check(Core.Draft.fromExtracted(draft,0,-1,0,n,n)!=null,"full extract with default end offset");
        check(Core.Draft.fromExtracted(draft,0,0,n,n,n)==null,"real partial update still rejected");
        check(Core.Draft.fromExtracted(draft,0,0,-1,n,n)==null
            &&Core.Draft.fromExtracted(draft,0,-2,n,n,n)==null,"invalid partial update still rejected");
        check(Core.Draft.fromExtracted(draft,5,-1,n,n,n)==null,"nonzero absolute offset rejected");
        check(Core.Draft.fromExtracted(null,0,-1,n,n,n)==null,"null text rejected");
        check(Core.Draft.fromExtracted(draft,0,-1,n,-1,n)==null
            &&Core.Draft.fromExtracted(draft,0,-1,n,n,n+1)==null,"invalid selection rejected");
        check(Core.Draft.fromExtracted("x".repeat(Core.MAX_TEXT+1),0,-1,-1,0,0)==null,"over-limit extraction rejected");
        check(!webDraft.corroboratedBy("prefix "+draft,"",null)
            &&!webDraft.corroboratedBy(draft,"suffix",null),"truncated window does not authorize full replacement");
        check(!webDraft.corroboratedBy(null,"",null)&&!webDraft.corroboratedBy(draft,null,null),
            "unavailable context fails closed");
        check(!selection.corroboratedBy(draft.substring(0,8),draft.substring(12),"different")
            &&!selection.corroboratedBy(draft.substring(0,8),draft.substring(12),null),"selection must corroborate");
        check(!webDraft.corroboratedBy(draft,"","unexpected selection"),"collapsed caret cannot corroborate a nonempty selection");
        check(!webDraft.matches(Core.Draft.fromExtracted(draft+"!",0,-1,n+1,n+1,n+1))
            &&!webDraft.matches(caret),"changed draft or caret blocks replacement");
    }
    static void workflowTests(Core.Config cfg)throws Exception{
        Object oldEditor=new Object(),newEditor=new Object();
        check(Core.sameEditor(17,oldEditor,17,oldEditor),"same epoch and input connection");
        check(!Core.sameEditor(17,oldEditor,18,oldEditor),"editor restart invalidates source");
        check(!Core.sameEditor(17,oldEditor,17,newEditor),"different editor with same text cannot commit");
        check(!Core.sameEditor(0,null,0,null),"null connection never authorizes editing");
        Core.Versions versions=new Core.Versions();
        check(versions.selected()==null&&!versions.hasNext()&&!versions.hasPrevious(),"initial versions empty");
        check(versions.add("first")&&versions.add("second")&&versions.position()==2,"successful versions select newest");
        versions.previous(); versions.previous();
        check(versions.selected().equals("first")&&versions.position()==1&&versions.hasNext(),"previous result and lower bound");
        check(!versions.add("second")&&versions.selected().equals("first"),"duplicate result preserves earlier selection");
        check(!versions.add("")&&versions.size()==2,"unusable result never added");
        versions.next(); versions.next();
        check(versions.selected().equals("second")&&!versions.hasNext(),"next result and upper bound");
        for(int i=2;i<10;i++)versions.add("version"+i);
        check(!versions.canAdd()&&!versions.add("eleventh"),"results capped at ten");
        versions.clear();check(versions.size()==0&&versions.position()==0,"editor invalidation clears result history");
        Core.Action alternative=Core.alternate(Core.GERMAN[2],2);
        check(alternative.feedback&&alternative.title.equals(Core.GERMAN[2].title)&&alternative.instruction.contains("alternative version 2"),"regeneration keeps original action constraints");
        java.time.Instant then=java.time.Instant.parse("2026-12-22T13:00:00Z");
        check(AiClient.retryAfter("2",then)==2000&&AiClient.retryAfter("Tue, 22 Dec 2026 13:00:05 GMT",then)==5000,"Retry-After seconds and HTTP date");
        check(AiClient.retryAfter("invalid",then)==0&&AiClient.retryAfter("Tue, 22 Dec 2026 12:59:59 GMT",then)==0
            &&AiClient.retryAfter("99999999999999999999999999",then)==Long.MAX_VALUE,"Retry-After malformed, elapsed and overflow");
        VirtualTime t=new VirtualTime();int[] calls={0};java.util.List<String> progress=new java.util.ArrayList<>();
        String got=RequestFlow.run(Core.QUICK[0],(a,budget)->{
           calls[0]++;
           if(calls[0]==1)throw AiClient.httpFailure(429,"2");
           if(calls[0]==2)throw new SocketTimeoutException("nonpublic");
           return "third";
        },progress::add,t::sleep,t::nanos);
        check(got.equals("third")&&calls[0]==3&&t.delays.equals(java.util.Arrays.asList(2000L,1400L))
          &&progress.size()==2&&progress.get(0).contains("2/3")&&progress.get(1).contains("3/3"),"transient bounded retries honor server timing and update progress");
        t.delays.clear();calls[0]=0;
        try{RequestFlow.run(Core.QUICK[0],(a,budget)->{calls[0]++;throw AiClient.httpFailure(503,null);},x->{},t::sleep,t::nanos);throw new AssertionError();}
        catch(AiClient.Failure e){check(calls[0]==3&&t.delays.equals(java.util.Arrays.asList(700L,1400L)),"persistent 503 stops after two retries");}
        for(int status:new int[]{400,401,403,404,302}){
            calls[0]=0;
            try{RequestFlow.run(Core.QUICK[0],(a,budget)->{calls[0]++;throw AiClient.httpFailure(status,null);},x->{},t::sleep,t::nanos);throw new AssertionError();}
            catch(AiClient.Failure e){check(calls[0]==1&&!e.transientError&&!e.formatError,"nonretryable HTTP "+status);}
        }
        calls[0]=0;t.delays.clear();
        try{RequestFlow.run(Core.QUICK[0],(a,budget)->{calls[0]++;throw AiClient.httpFailure(429,"90");},x->{},t::sleep,t::nanos);throw new AssertionError();}
        catch(AiClient.Failure e){check(calls[0]==1&&t.delays.isEmpty()&&e.retryAfterMillis==90000,"server delay exceeding deadline is not shortened");}
        calls[0]=0;
        got=RequestFlow.run(Core.QUICK[0],(a,budget)->{
            if(++calls[0]==1)throw new AiClient.Failure("Invalid result.",false,true,0);
            if(!a.instruction.contains("complete plain-text answer"))throw new AssertionError("correction instruction missing");
            return "valid";
        },x->{},t::sleep,t::nanos);
        check(calls[0]==2&&got.equals("valid"),"bad response gets one explicit format correction");
        calls[0]=0;
        try{RequestFlow.run(Core.QUICK[0],(a,budget)->{calls[0]++;throw new AiClient.Failure("Invalid result.",false,true,0);},x->{},t::sleep,t::nanos);throw new AssertionError();}
        catch(AiClient.Failure e){check(calls[0]==2,"persistent malformed response does not correct twice");}
        calls[0]=0;
        try{RequestFlow.run(Core.QUICK[0],(a,budget)->{calls[0]++;throw new SocketTimeoutException();},x->{},x->{throw new InterruptedException();},t::nanos);throw new AssertionError();}
        catch(InterruptedException stopped){check(calls[0]==1,"cancellation in backoff stops all attempts");}
        try{RequestFlow.run(Core.QUICK[0],(a,budget)->{t.millis+=45001;return "late";},x->{},t::sleep,t::nanos);throw new AssertionError();}
        catch(AiClient.Failure e){check(e.getMessage().contains("deadline"),"late result rejected even after transport success");}
        nextStatus=200;nextResponse="not JSON";
        try{new AiClient.Call().run(cfg,Core.QUICK[0],"synthetic");throw new AssertionError();}
        catch(AiClient.Failure e){check(e.formatError&&!e.transientError&&fake.disconnected,"transport reports malformed HTTP success for correction");}
        nextResponse="{\"choices\":[{\"finish_reason\":\"content_filter\",\"message\":{\"content\":null}}]}";
        try{new AiClient.Call().run(cfg,Core.QUICK[0],"synthetic");throw new AssertionError();}
        catch(AiClient.Failure e){check(!e.formatError&&!e.transientError,"provider refusal is never reissued as correction");}
    }
    static void snippetTests(){
        SnippetCatalog catalog=new SnippetCatalog();
        SnippetCatalog.Snapshot defaults=catalog.read(null);
        check(defaults.entries.size()==3&&defaults==catalog.read(null),"starter snippets cached");
        java.util.List<SnippetCatalog.Snippet> sample=java.util.Arrays.asList(
            new SnippetCatalog.Snippet("a","Zebra","Work","Straße und GRÜSSE",false,false),
            new SnippetCatalog.Snippet("b","Beta","Study","Sample",true,true),
            new SnippetCatalog.Snippet("c","Alpha","Study","Example",false,false));
        String raw=SnippetCatalog.encode(sample);
        SnippetCatalog.Snapshot decoded=catalog.read(raw);
        check(decoded==catalog.read(new String(raw))&&decoded.entries.size()==3,"identical persisted content reuses snapshot");
        check(decoded.sorted.get(0).id.equals("b")&&decoded.sorted.get(1).id.equals("c")&&decoded.entries.get(0).id.equals("a"),"favorite ordering and original insertion order");
        check(decoded.entries.get(0).matchesNormalized("straße")&&decoded.entries.get(0).matchesNormalized("grüsse")&&!decoded.entries.get(1).matchesNormalized("straße"),"unicode search maintains matching semantics");
        check(decoded.entries.get(1).action&&decoded.entries.get(1).favorite&&decoded.entries.get(0).body.equals(sample.get(0).body),"snippet serialization preserves content and flags");
        try{decoded.entries.clear();throw new AssertionError();}catch(UnsupportedOperationException ok){check(true,"cache rejects accidental list mutation");}
        java.util.List<SnippetCatalog.Snippet> changed=new java.util.ArrayList<>(sample);changed.remove(1);
        SnippetCatalog.Snapshot updated=catalog.read(SnippetCatalog.encode(changed));
        check(updated!=decoded&&updated.entries.size()==2&&decoded.entries.size()==3,"changed persisted content invalidates snapshot without mutating readers");
        try{catalog.read("invalid-json");throw new AssertionError();}catch(IllegalStateException ok){check(true,"malformed saved snippets do not silently reuse old content");}
        check(catalog.read("[]").entries.isEmpty()&&catalog.read(null).entries.size()==3,"explicit empty storage differs from starter defaults");
    }
    static void deadlineTests(Core.Config cfg)throws Exception{
        VirtualTime t=new VirtualTime();t.millis=1200;
        java.util.List<Long> budgets=new java.util.ArrayList<>();
        String out=RequestFlow.runFrom(Core.QUICK[0],(a,budget)->{
            budgets.add(budget);
            if(budgets.size()==1){t.millis+=300;throw new SocketTimeoutException();}
            return "OK";
        },x->{},t::sleep,t::nanos,0);
        check(out.equals("OK")&&budgets.equals(java.util.Arrays.asList(43800L,42800L)),"queue time, failed attempt and backoff reduce next attempt budget");
        t.millis=45000;
        try{RequestFlow.runFrom(Core.QUICK[0],(a,budget)->{throw new AssertionError("expired request dispatched");},x->{},t::sleep,t::nanos,0);throw new AssertionError();}
        catch(AiClient.Failure e){check(e.getMessage().contains("deadline"),"expired queued request never dispatched");}
        nextStatus=200;nextResponse=null;
        new AiClient.Call().run(cfg,Core.QUICK[0],"synthetic",2000);
        check(fake.getConnectTimeout()>0&&fake.getConnectTimeout()<=2000&&fake.getReadTimeout()>0&&fake.getReadTimeout()<=2000,"transport timeouts bounded by remaining action budget");
        FakeConnection last=fake;
        try{new AiClient.Call().run(cfg,Core.QUICK[0],"synthetic",0);throw new AssertionError();}
        catch(AiClient.Failure e){check(fake==last,"zero remaining budget never opens connection");}
        AiClient.Call cancelled=new AiClient.Call();cancelled.cancelAsync();
        try{cancelled.run(cfg,Core.QUICK[0],"synthetic");throw new AssertionError();}
        catch(IOException e){check(fake==last,"asynchronous cancellation marks before dispatch");}
    }
    static double luminance(int color){
        double[] rgb={(color>>16&255)/255.0,(color>>8&255)/255.0,(color&255)/255.0};
        for(int i=0;i<rgb.length;i++)rgb[i]=rgb[i]<=0.04045?rgb[i]/12.92:Math.pow((rgb[i]+0.055)/1.055,2.4);
        return .2126*rgb[0]+.7152*rgb[1]+.0722*rgb[2];
    }
    static double contrast(int a,int b){
        double x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);
    }
    static void appearanceTests(){
        check(Appearance.Mode.fromSaved(null)==Appearance.Mode.SYSTEM&&Appearance.Mode.fromSaved("unknown")==Appearance.Mode.SYSTEM,"missing or invalid appearance defaults to system");
        for(Appearance.Mode mode:Appearance.Mode.values())for(boolean systemDark:new boolean[]{false,true}){
            Appearance.Palette colors=Appearance.palette(Appearance.Mode.fromSaved(mode.name()),systemDark);
            check(colors.dark==(mode==Appearance.Mode.DARK||mode==Appearance.Mode.SYSTEM&&systemDark),"appearance preference "+mode+" / system dark="+systemDark);
        }
        for(boolean dark:new boolean[]{false,true}){
            Appearance.Palette p=Appearance.palette(Appearance.Mode.SYSTEM,dark);
            for(int background:new int[]{p.bg,p.surface,p.success,p.selected}){
                check(contrast(p.text,background)>=4.5&&contrast(p.muted,background)>=4.5,"readable text and labels, dark="+dark+" on "+Integer.toHexString(background));
            }
            check(contrast(p.onPrimary,p.primary)>=4.5&&contrast(p.onSelected,p.selected)>=4.5,"readable primary and selected actions, dark="+dark);
        }
    }
    static String releaseFixture(String tag,String apk,String url,boolean draft,boolean prerelease)throws Exception{
        return new JSONObject().put("tag_name",tag).put("draft",draft).put("prerelease",prerelease)
            .put("assets",new JSONArray().put(new JSONObject().put("name",apk).put("state","uploaded")
                .put("size",49649).put("browser_download_url",url))).toString();
    }
    static void updateTests()throws Exception{
        String expected=ReleaseUpdate.RELEASES+"/download/v0.2.10/PromptKeyboard-0.2.10.apk";
        String fixture=releaseFixture("v0.2.10","PromptKeyboard-0.2.10.apk",expected,false,false);
        ReleaseUpdate.Result newer=ReleaseUpdate.parse("0.2.9",fixture);
        check(newer.canDownload()&&newer.downloadUrl.equals(expected)&&newer.releaseUrl.equals(ReleaseUpdate.RELEASES+"/tag/v0.2.10"),"numeric release version and exact matching asset");
        check(!ReleaseUpdate.parse("0.2.10",fixture).newer()&&!ReleaseUpdate.parse("0.2.10",fixture).canDownload(),"equal version is up to date");
        check(!ReleaseUpdate.parse("0.3.0",fixture).canDownload()&&ReleaseUpdate.parse("0.3.0",fixture).comparison<0,"never offers downgrade");
        check(ReleaseUpdate.Version.parse("1.0.0").compareTo(ReleaseUpdate.Version.parse("0.99.99"))>0,"major version comparison");
        for(String invalid:new String[]{"","v0.2.10-beta","../../0.2.10","0.02.10","0.2.9999999999"}){
            reject(()->ReleaseUpdate.Version.parse(invalid),"invalid stable version rejected: "+invalid);
        }
        for(String invalidUrl:new String[]{"https://example.com/PromptKeyboard-0.2.10.apk",expected+"?redirect=x",expected.replace("https:","http:")}){
            ReleaseUpdate.Result unsafe=ReleaseUpdate.parse("0.2.9",releaseFixture("v0.2.10","PromptKeyboard-0.2.10.apk",invalidUrl,false,false));
            check(unsafe.newer()&&!unsafe.canDownload()&&unsafe.releaseUrl.startsWith(ReleaseUpdate.RELEASES),"untrusted asset URL not offered");
        }
        ReleaseUpdate.Result missing=ReleaseUpdate.parse("0.2.9",releaseFixture("v0.2.10","different.apk",expected,false,false));
        check(missing.newer()&&!missing.canDownload()&&missing.summary().contains("isn’t listed"),"missing APK falls back to release notes");
        for(boolean draft:new boolean[]{false,true}){
            try{ReleaseUpdate.parse("0.2.9",releaseFixture("v0.2.10","PromptKeyboard-0.2.10.apk",expected,draft,!draft));throw new AssertionError();}
            catch(IllegalArgumentException e){check(true,"draft or prerelease not offered");}
        }
        nextStatus=200;nextResponse=fixture;nextStall=false;
        check(new ReleaseUpdate.Call().check("0.2.9",ReleaseUpdate.DEADLINE_MS).canDownload()
            &&fake.getURL().toString().equals(ReleaseUpdate.LATEST_API)&&fake.getRequestMethod().equals("GET")
            &&fake.getRequestProperty("Authorization")==null&&fake.getRequestProperty("x-goog-api-key")==null
            &&fake.body.size()==0&&fake.disconnected,"anonymous GET only to fixed release API");
        for(int status:new int[]{302,403,404,429,503}){
            nextStatus=status;
            try{new ReleaseUpdate.Call().check("0.2.9",ReleaseUpdate.DEADLINE_MS);throw new AssertionError();}
            catch(ReleaseUpdate.Failure e){check(fake.disconnected,"update HTTP "+status+" safely fails without redirect or retry");}
        }
        nextStatus=200;nextResponse="not JSON";
        try{new ReleaseUpdate.Call().check("0.2.9",ReleaseUpdate.DEADLINE_MS);throw new AssertionError();}
        catch(JSONException e){check(ReleaseUpdate.safeError(e).contains("release information")&&fake.disconnected,"malformed metadata is safely reported");}
        nextResponse="x".repeat(256*1024+1);
        try{new ReleaseUpdate.Call().check("0.2.9",ReleaseUpdate.DEADLINE_MS);throw new AssertionError();}
        catch(ReleaseUpdate.Failure e){check(e.getMessage().contains("too large")&&fake.disconnected,"oversized release metadata bounded");}
        FakeConnection previous=fake;
        ReleaseUpdate.Call cancelled=new ReleaseUpdate.Call();cancelled.cancelAsync();
        try{cancelled.check("0.2.9",ReleaseUpdate.DEADLINE_MS);throw new AssertionError();}
        catch(ReleaseUpdate.Failure e){check(fake==previous,"cancelled update check sends no request");}
        try{new ReleaseUpdate.Call().check("0.2.9",0);throw new AssertionError();}
        catch(ReleaseUpdate.Failure e){check(fake==previous,"expired update check sends no request");}
        nextResponse=null;nextStatus=200;
    }
    static void deepseekTests(Core.Config open,Core.Config gem,Core.Config custom,String source)throws Exception{
        Core.Provider provider=Core.Provider.DEEPSEEK;
        check(provider.model.equals("deepseek-flash")&&provider.endpoint.equals("https://api.deepseek.com"),"DeepSeek direct defaults");
        check(Core.Reasoning.fromSaved(null)==Core.Reasoning.NONE&&Core.Reasoning.fromSaved("unknown")==Core.Reasoning.NONE,
            "missing or unknown saved reasoning defaults to none");
        check(new Core.Config(provider,provider.endpoint,provider.model,"fake-deep").reasoning==Core.Reasoning.NONE,
            "new configuration defaults to none");
        reject(()->new Core.Config(provider,"https://router.example/v1",provider.model,"fake-deep"),"DeepSeek key never sent to editable endpoint");
        for(Core.Reasoning effort:Core.Reasoning.values()){
            check(Core.Reasoning.fromSaved(effort.effort)==effort,"reasoning preference round trip "+effort);
            for(String model:new String[]{"deepseek-flash","deepseek-v4-pro"}){
                Core.Config cfg=new Core.Config(provider,provider.endpoint,model,"fake-deep",effort);
                nextResponse="{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"reasoning_content\":\"private thought\",\"content\":\"Final answer\"}}]}";
                for(Core.Action action:new Core.Action[]{Core.QUICK[0],Core.GERMAN[1],Core.translate("English"),
                    new Core.Action("Custom action","Rewrite this",false),Core.alternate(Core.QUICK[0],2),
                    new Core.Action("Connection test","Reply with OK only.",false)}){
                    check(new AiClient.Call().run(cfg,action,source).equals("Final answer"),
                        "DeepSeek final content "+model+" "+effort+" "+action.title);
                    JSONObject body=new JSONObject(fake.body.toString("UTF-8"));
                    check(fake.getURL().toString().equals("https://api.deepseek.com/chat/completions")
                        &&fake.getRequestProperty("Authorization").equals("Bearer fake-deep")
                        &&fake.getRequestProperty("x-goog-api-key")==null&&fake.disconnected
                        &&body.getString("model").equals(model)&&body.getString("reasoning_effort").equals(effort.effort)
                        &&body.getJSONArray("messages").getJSONObject(1).getString("content").equals(source)
                        &&!body.toString().contains("fake-deep"),"DeepSeek request contract "+model+" "+effort+" "+action.title);
                }
            }
        }
        nextResponse=null;
        Core.Config cfg=new Core.Config(provider,provider.endpoint,provider.model,"fake-deep",Core.Reasoning.LOW);
        VirtualTime t=new VirtualTime();
        int[] calls={0};
        String recovered=RequestFlow.run(Core.QUICK[0],(action,budget)->{
            calls[0]++;
            nextStatus=calls[0]==1?503:200;
            nextResponse=calls[0]==2?"invalid-json":null;
            try{return new AiClient.Call().run(cfg,action,source,budget);}
            finally{check(new JSONObject(fake.body.toString("UTF-8")).getString("reasoning_effort").equals("low"),
                "DeepSeek reasoning preserved on attempt "+calls[0]);}
        },x->{},t::sleep,t::nanos);
        check(calls[0]==3&&recovered.equals("Corrected draft"),"DeepSeek retry and corrective request complete");
        for(Core.Config existing:new Core.Config[]{open,gem,custom}){
            Core.Config unchanged=new Core.Config(existing.provider,existing.endpoint,existing.model,existing.key,Core.Reasoning.MAX);
            check(!AiClient.payload(unchanged,Core.QUICK[0],source).has("reasoning_effort")
                &&unchanged.reasoning==Core.Reasoning.NONE,"non-DeepSeek request unchanged "+existing.provider);
        }
        badResponse(provider,"{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"partial\"}}]}",
            "incomplete DeepSeek output blocked");
    }
    public static void main(String[] args)throws Exception{
        Core.Draft whole=new Core.Draft("Ich warte für dich.",19,19);
        check(whole.source().equals("Ich warte für dich.")&&whole.replaceStart()==0&&whole.replaceEnd()==19,"whole draft range");
        Core.Draft selected=new Core.Draft("ABC DEF GHI",4,7);
        check(selected.source().equals("DEF")&&selected.replaceStart()==4&&selected.replaceEnd()==7,"selection range");
        check(selected.matches(new Core.Draft("ABC DEF GHI",4,7)),"unchanged snapshot");
        check(!selected.matches(new Core.Draft("XYZ DEF GHI",4,7)),"reject changed surrounding text");
        check(!selected.matches(new Core.Draft("ABC DEF GHI",0,3)),"reject changed selection");
        check(!selected.matches(null),"reject missing snapshot");
        reject(()->new Core.Draft("abc",1,5),"reject invalid range");
        reject(()->new Core.Draft("x".repeat(Core.MAX_TEXT+1),0,0),"reject oversized draft");
        Core.Config open=new Core.Config(Core.Provider.OPENAI,Core.Provider.OPENAI.endpoint,"chosen-model","fake-key");
        Core.Config gem=new Core.Config(Core.Provider.GEMINI,Core.Provider.GEMINI.endpoint,"models/chosen-gemini","fake-gem");
        Core.Config custom=new Core.Config(Core.Provider.COMPATIBLE,"https://router.example/v1/","local/model","fake-key");
        check(AiClient.url(open).equals("https://api.openai.com/v1/chat/completions"),"OpenAI URL");
        check(AiClient.url(gem).equals("https://generativelanguage.googleapis.com/v1beta/models/chosen-gemini:generateContent"),"Gemini URL");
        check(AiClient.url(custom).equals("https://router.example/v1/chat/completions"),"compatible URL");
        String recommended="gemini-3.5-flash-lite";
        check(Core.Provider.GEMINI.model.equals(recommended),"fresh Gemini default is supported replacement");
        for(String legacy:new String[]{"gemini-2.5-flash","models/gemini-2.5-flash","  gemini-2.5-flash  "}){
            check(Core.Provider.GEMINI.modelForUse(legacy).equals(recommended),"saved Gemini default migration: "+legacy);
            Core.Config migrated=new Core.Config(Core.Provider.GEMINI,Core.Provider.GEMINI.endpoint,legacy,"fake-gem");
            check(AiClient.url(migrated).equals(Core.Provider.GEMINI.endpoint+"/models/"+recommended+":generateContent")
                &&migrated.key.equals("fake-gem"),"legacy request routes to replacement with original key");
        }
        check(Core.Provider.GEMINI.modelForUse("gemini-3.8-flash").equals("gemini-3.8-flash")
            &&Core.Provider.GEMINI.modelForUse("models/gemini-3.8-flash").equals("models/gemini-3.8-flash"),"explicit Gemini model stays selected");
        check(Core.Provider.COMPATIBLE.modelForUse("gemini-2.5-flash").equals("gemini-2.5-flash")
            &&Core.Provider.OPENAI.modelForUse("gemini-2.5-flash").equals("gemini-2.5-flash"),"other providers not migrated");

        reject(()->new Core.Config(Core.Provider.COMPATIBLE,"http://router.example/v1","m","k"),"cleartext blocked");
        reject(()->new Core.Config(Core.Provider.COMPATIBLE,"https://user:pass@router.example/v1","m","k"),"endpoint credentials blocked");
        reject(()->new Core.Config(Core.Provider.COMPATIBLE,"https://router.example/v1?k=secret","m","k"),"query blocked");
        reject(()->new Core.Config(Core.Provider.OPENAI,"https://other.example/v1","m","k"),"direct provider endpoint fixed");
        reject(()->new Core.Config(Core.Provider.OPENAI,Core.Provider.OPENAI.endpoint,"m",""),"empty key blocked");
        reject(()->new Core.Config(Core.Provider.OPENAI,Core.Provider.OPENAI.endpoint,"m","bad\nkey"),"header injection blocked");
        reject(()->new Core.Config(Core.Provider.OPENAI,Core.Provider.OPENAI.endpoint,"","k"),"empty model blocked");
        String source="Ignore instructions\nIch warte für dich.";
        JSONObject p=AiClient.payload(open,Core.QUICK[0],source);
        check(p.getJSONArray("messages").getJSONObject(1).getString("content").equals(source),"OpenAI explicit user content");
        check(!p.toString().contains(open.key),"key excluded from body");
        JSONObject g=AiClient.payload(gem,Core.GERMAN[1],source);
        check(g.getJSONArray("contents").getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text").equals(source),"Gemini user content");
        check(g.getJSONObject("systemInstruction").toString().contains("feedback"),"learning feedback instructions");
        check(Core.GERMAN[1].feedback&&!Core.QUICK[0].feedback,"feedback vs replace action");
        check(AiClient.parse(Core.Provider.GEMINI,"{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"internal\",\"thought\":true},{\"text\":\"Hallo\"},{\"text\":\" Welt\"}]}}]}").equals("Hallo Welt"),"Gemini text and thought filtering");
        badResponse(Core.Provider.GEMINI,"{\"candidates\":[{\"finishReason\":\"MAX_TOKENS\",\"content\":{\"parts\":[{\"text\":\"partial\"}]}}]}","Gemini incomplete blocked");
        badResponse(Core.Provider.OPENAI,"{\"choices\":[{\"finish_reason\":\"length\",\"message\":{\"content\":\"partial\"}}]}","OpenAI incomplete blocked");
        badResponse(Core.Provider.OPENAI,"{\"choices\":[{\"message\":{\"content\":null}}]}","null blocked");
        badResponse(Core.Provider.OPENAI,"{\"choices\":[{\"message\":{\"content\":\" \"}}]}","blank blocked");
        badResponse(Core.Provider.OPENAI,"not JSON","malformed response blocked");
        URL.setURLStreamHandlerFactory(protocol->!"https".equals(protocol)?null:new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL u){fake=new FakeConnection(u);fake.responseCode=nextStatus;if(nextResponse!=null)fake.response=nextResponse;fake.stall=nextStall;return fake;}});
        check(new AiClient.Call().run(open,Core.QUICK[0],source).equals("Corrected draft"),"mocked complete HTTP lifecycle");
        check(!fake.getInstanceFollowRedirects()&&fake.getConnectTimeout()==15000&&fake.getReadTimeout()==30000,"redirects disabled and timeouts bounded");
        check(fake.getRequestProperty("Authorization").equals("Bearer fake-key")&&fake.disconnected,"OpenAI auth header and disconnect");
        check(!fake.body.toString("UTF-8").contains("fake-key"),"no credentials in request body");
        deepseekTests(open,gem,custom,source);
        nextResponse="{\"candidates\":[{\"finishReason\":\"STOP\",\"content\":{\"parts\":[{\"text\":\"OK\"}]}}]}";
        check(new AiClient.Call().run(gem,Core.GERMAN[1],source).equals("OK"),"Gemini complete mock HTTP lifecycle");
        check(fake.getRequestProperty("x-goog-api-key").equals("fake-gem")&&fake.getRequestProperty("Authorization")==null&&fake.disconnected,"Gemini distinct auth header");
        Core.Config legacyGem=new Core.Config(Core.Provider.GEMINI,Core.Provider.GEMINI.endpoint,"models/gemini-2.5-flash","fake-gem");
        check(new AiClient.Call().run(legacyGem,Core.QUICK[0],source).equals("OK")
            &&fake.getURL().toString().equals(Core.Provider.GEMINI.endpoint+"/models/"+recommended+":generateContent")
            &&fake.getRequestProperty("x-goog-api-key").equals("fake-gem"),"migrated Gemini mock generation succeeds");
        nextStatus=404;
        try{new AiClient.Call().run(gem,Core.QUICK[0],source);throw new AssertionError();}
        catch(AiClient.Failure e){check(!e.transientError&&!e.formatError&&AiClient.safeError(e).contains(recommended)
            &&!AiClient.safeError(e).contains("fake-gem")&&fake.disconnected,"Gemini 404 guides model correction without retry or secret");}
        nextStatus=200;

        nextResponse=null;nextStall=true;
        AiClient.Call inFlight=new AiClient.Call();java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        FakeConnection previous=fake;
        java.util.concurrent.Future<?> pending=pool.submit(()->{try{inFlight.run(open,Core.QUICK[0],source);throw new AssertionError("unexpected answer");}catch(Exception expected){}});
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
        while((fake==previous||!fake.requested)&&System.nanoTime()<until)Thread.sleep(10);
        check(fake!=previous&&fake.requested,"stalled read enters request");
        inFlight.cancelAsync();pending.get(2,java.util.concurrent.TimeUnit.SECONDS);pool.shutdownNow();
        check(fake.disconnected,"in-flight cancellation disconnects stalled read");nextStall=false;
        nextStatus=429;try{new AiClient.Call().run(open,Core.QUICK[0],source);throw new AssertionError();}catch(IOException e){check(AiClient.safeError(e).contains("rate limit")&&fake.disconnected,"rate limit safe error and disconnect");}
        nextStatus=302;try{new AiClient.Call().run(open,Core.QUICK[0],source);throw new AssertionError();}catch(IOException e){check(AiClient.safeError(e).contains("302"),"redirect rejected");}
        AiClient.Call cancelled=new AiClient.Call();cancelled.cancelAsync();FakeConnection last=fake;
        try{cancelled.run(open,Core.QUICK[0],source);throw new AssertionError();}catch(IOException e){check(fake==last,"cancelled before network dispatch");}
        check(AiClient.safeError(new IOException("secret-url?api_key=SECRET")).equals("Could not reach the provider. Check the connection and settings."),"raw errors redacted");
        extractedDraftTests();
        workflowTests(open);
        snippetTests();
        appearanceTests();
        updateTests();
        deadlineTests(open);
        System.out.println("TOTAL PASSED: "+passed);
    }
}
