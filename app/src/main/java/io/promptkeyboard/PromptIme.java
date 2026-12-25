package io.promptkeyboard;

import android.content.*;
import android.inputmethodservice.InputMethodService;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class PromptIme extends InputMethodService {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ThreadPoolExecutor worker=(ThreadPoolExecutor)Executors.newFixedThreadPool(2);
    private Ui ui;private Store store;private LinearLayout root, panel;private ScrollView keyboardScroll;
    private AiClient.Call call;private Future<?> future;private long generation=0, editorEpoch=0;
    private final Core.Versions versions=new Core.Versions();
    private Core.Draft original;private Core.Action currentAction;private String inputSource;private long originalEpoch;
    private InputConnection originalConnection;
    private Runnable requestDeadline;
    private ReplaceFlow replacement;private boolean replaceBlocked;
    private long manualRetryAt;
    private boolean snippetsTab, searchOpen;private String query="",category="All";
    @Override public void onCreate(){super.onCreate();store=new Store(this);ui=new Ui(this,store.appearance());}
    @Override public boolean onEvaluateFullscreenMode(){return false;}
    @Override public View onCreateInputView(){
        refreshAppearance();
        ScrollView scroll=new ScrollView(ui.c);keyboardScroll=scroll;scroll.setFillViewport(false);scroll.setBackgroundColor(ui.colors.bg);
        root=ui.column();root.setPadding(ui.dp(16),ui.dp(12),ui.dp(16),ui.dp(10));scroll.addView(root);
        // Keep the host draft visible, even on small displays.
        scroll.setLayoutParams(new ViewGroup.LayoutParams(-1,Math.min(ui.dp(500),(int)(getResources().getDisplayMetrics().heightPixels*.60))));
        home();return scroll;
    }
    @Override public void onStartInput(EditorInfo info,boolean restarting){super.onStartInput(info,restarting);editorEpoch++;invalidate();}
    @Override public void onStartInputView(EditorInfo info,boolean restarting){
        super.onStartInputView(info,restarting);refreshAppearance();if(root!=null)home();
    }
    private void refreshAppearance(){
        ui=new Ui(this,store.appearance());
        if(keyboardScroll!=null)keyboardScroll.setBackgroundColor(ui.colors.bg);
        if(getWindow()!=null)ui.styleBars(getWindow().getWindow(),false);
    }
    @Override public void onFinishInputView(boolean finishingInput){editorEpoch++;invalidate();super.onFinishInputView(finishingInput);}
    @Override public void onFinishInput(){editorEpoch++;invalidate();super.onFinishInput();}
    @Override public void onDestroy(){invalidate();worker.shutdownNow();super.onDestroy();}
    private void clearDeadline(){
        if(requestDeadline!=null){main.removeCallbacks(requestDeadline);requestDeadline=null;}
    }
    private void stopRequest(){
        generation++;clearDeadline();
        if(call!=null){call.cancelAsync();call=null;}
        if(future!=null){future.cancel(true);future=null;worker.purge();}
    }
    private void invalidate(){
        stopRequest();
        if(replacement!=null){replacement.cancel();replacement=null;}replaceBlocked=false;
        original=null;inputSource=null;currentAction=null;originalConnection=null;
        versions.clear();manualRetryAt=0;
    }
    private boolean sameEditor(){
        return allowed()&&Core.sameEditor(originalEpoch,originalConnection,editorEpoch,getCurrentInputConnection());
    }
    private boolean allowed(){
        EditorInfo i=getCurrentInputEditorInfo();if(i==null||getCurrentInputConnection()==null)return false;
        int cls=i.inputType&InputType.TYPE_MASK_CLASS, var=i.inputType&InputType.TYPE_MASK_VARIATION;
        if(cls!=InputType.TYPE_CLASS_TEXT)return false;
        return var!=InputType.TYPE_TEXT_VARIATION_PASSWORD&&var!=InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            &&var!=InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD&&(i.imeOptions&EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)==0;
    }
    private Core.Draft snapshot(){return snapshot(Core.MAX_TEXT);}
    private Core.Draft snapshot(int maxText){
        if(!allowed())return null;
        InputConnection c=getCurrentInputConnection();if(c==null)return null;
        try{
            ExtractedTextRequest req=new ExtractedTextRequest();req.hintMaxChars=maxText+1;req.hintMaxLines=1000;
            ExtractedText e=c.getExtractedText(req,0);
            if(e==null)return null;
            Core.Draft d=Core.Draft.fromExtracted(e.text,e.startOffset,e.partialStartOffset,e.partialEndOffset,
                e.selectionStart,e.selectionEnd,maxText);
            if(d==null)return null;
            // Reject incomplete/contradictory extracts instead of accidentally overwriting a larger draft.
            CharSequence before=c.getTextBeforeCursor(maxText+1,0), after=c.getTextAfterCursor(maxText+1,0);
            CharSequence selection=c.getSelectedText(0);
            return d.corroboratedBy(before,after,selection)?d:null;
        }catch(RuntimeException ex){return null;}
    }
    private String selectedOnly(){
        if(!allowed())return null;
        try{CharSequence text=getCurrentInputConnection().getSelectedText(0);
            return text!=null&&text.length()<=Core.MAX_TEXT?text.toString():null;}
        catch(RuntimeException e){return null;}
    }
    private void base(String title,boolean tabs){
        if(root==null)return;root.removeAllViews();
        LinearLayout header=ui.row();ui.weight(header,ui.heading(title));header.addView(ui.button("Settings",false,()->openApp("settings")));ui.add(root,header);ui.gap(root,10);
        if(tabs){ui.pair(root,ui.tab("AI Actions",!snippetsTab,()->{invalidate();snippetsTab=false;home();}),
                ui.tab("Snippets",snippetsTab,()->{invalidate();snippetsTab=true;home();}));}
        panel=ui.column();ui.add(root,panel);
    }
    private void foot(){
        ui.gap(root,6);LinearLayout row=ui.row();ui.weight(row,ui.button("Back to keyboard",false,this::backKeyboard));ui.gap(row,10);row.addView(ui.small("Never auto-send"));ui.add(root,row);
    }
    private void backKeyboard(){
        invalidate();
        // Let Android choose the previous keyboard; fallback presents its picker.
        boolean switched=false;try{switched=switchToPreviousInputMethod();}catch(RuntimeException ignored){}
        if(!switched)((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();
    }
    private void openApp(String page){
        invalidate();Intent i=new Intent(this,MainActivity.class).putExtra("page",page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(i);
    }
    private void home(){
        if(root==null)return;base("Prompt Keyboard",true);
        if(!allowed()){ui.add(panel,ui.card("Unavailable for this field","Prompt Keyboard does not read or insert into passwords, private, or non-text fields.",ui.colors.surface,null));foot();return;}
        if(snippetsTab)snippets();else{
            ui.add(panel,ui.small("Quick actions · selected text or current draft"));ui.gap(panel,8);
            ui.pair(panel,ui.card("Proofread","Grammar & spelling",ui.colors.surface,()->start(Core.QUICK[0])),
                ui.card("Rewrite","Clear, natural tone",ui.colors.surface,()->start(Core.QUICK[1])));
            ui.pair(panel,ui.card("Shorten","Keep the meaning",ui.colors.surface,()->start(Core.QUICK[2])),
                ui.card("Translate","Choose language",ui.colors.surface,this::languages));
            ui.pair(panel,ui.card("German learning","Explanations & feedback",ui.colors.surface,this::german),
                ui.card("Custom action","Use a saved instruction",ui.colors.surface,this::custom));
        }foot();
    }
    private void options(String name,String[] labels,Consumer<Integer> pick){
        base(name,false);for(int i=0;i<labels.length;i++){final int index=i;ui.add(panel,ui.button(labels[i],false,()->pick.accept(index)));ui.gap(panel,6);}
        ui.add(panel,ui.button("Cancel",false,this::home));foot();
    }
    private void languages(){String[] names={"German","English","Vietnamese","French","Spanish"};options("Translate",names,i->start(Core.translate(names[i])));}
    private void german(){base("German learning",false);
        for(int i=0;i<Core.GERMAN.length;i+=2){Core.Action a=Core.GERMAN[i],b=Core.GERMAN[i+1];ui.pair(panel,
            ui.card(a.title,a.feedback?"Learning feedback":"Natural rewrite",ui.colors.surface,()->start(a)),
            ui.card(b.title,b.feedback?"Learning feedback":"Natural rewrite",ui.colors.surface,()->start(b)));}
        ui.add(panel,ui.button("Back to actions",false,this::home));foot();
    }
    private void custom(){
        base("Custom action",false);boolean any=false;
        List<SnippetCatalog.Snippet> entries;try{entries=store.snippets();}catch(RuntimeException e){entries=Collections.emptyList();ui.add(panel,ui.small("Saved prompts could not be read."));}
        for(SnippetCatalog.Snippet s:entries)if(s.action){any=true;ui.add(panel,ui.card(s.title,s.body,ui.colors.surface,()->start(new Core.Action(s.title,s.body,false))));ui.gap(panel,8);}
        if(!any)ui.add(panel,ui.small("Create an AI instruction in the snippet manager."));
        ui.add(panel,ui.button("Manage prompts",false,()->openApp("snippets")));ui.gap(panel,8);
        ui.add(panel,ui.button("Back to actions",false,this::home));foot();
    }
    private void start(Core.Action action){
        if(call!=null)return;
        invalidate();
        long epoch=editorEpoch;InputConnection connection=getCurrentInputConnection();
        Core.Draft d=snapshot();String source=d==null?selectedOnly():d.source();
        if(source==null||source.trim().isEmpty()||!Core.sameEditor(epoch,connection,editorEpoch,getCurrentInputConnection())){
            base("No readable draft",false);
            ui.line(panel,"Select text or type a draft","This editor did not provide a verifiable text snapshot. No text was sent.");
            ui.add(panel,ui.button("Back to actions",false,this::home));foot();return;
        }
        original=d;inputSource=source;originalEpoch=epoch;originalConnection=connection;currentAction=action;
        launchRequest(false);
    }
    private void returnAfterRequest(){
        stopRequest();
        if(versions.hasResult()&&sameEditor())showResult();
        else{invalidate();home();}
    }
    private void launchRequest(boolean regenerate){
        if(call!=null||replacement!=null||inputSource==null||currentAction==null)return;
        if(!sameEditor()){invalidate();home();return;}
        if(regenerate&&(!versions.hasResult()||!versions.canAdd()))return;
        long remaining=manualRetryAt-SystemClock.elapsedRealtime();
        if(remaining>0){toast("Provider requested a wait. Try again in "+((remaining-1)/1000+1)+" s.");return;}
        Core.Config cfg;
        try{cfg=store.config();}catch(Exception e){
            base("No provider configured",false);ui.line(panel,"Set up your AI provider","Add an API key, choose a model, and save settings before using AI.");
            ui.pair(panel,ui.button(versions.hasResult()?"Back to result":"Cancel",false,this::returnAfterRequest),
                ui.button("Configure provider",true,()->openApp("settings")));foot();return;
        }
        Core.Action action=regenerate?Core.alternate(currentAction,versions.size()+1):currentAction;
        String source=inputSource;
        base(currentAction.title,false);
        TextView progress=ui.heading(regenerate?"Generating another version…":"Processing…");
        ui.add(panel,progress);
        ui.add(panel,ui.small("Using "+cfg.provider.label+". Your draft is unchanged."+
                (regenerate?" Saved versions are kept.":"")));
        ProgressBar spinner=ui.progress();panel.addView(spinner,new LinearLayout.LayoutParams(ui.dp(36),ui.dp(36)));ui.gap(panel,10);
        ui.add(panel,ui.button("Cancel",false,this::returnAfterRequest));foot();
        final long token=++generation;final AiClient.Call req=new AiClient.Call();call=req;
        requestDeadline=()->{
            if(token!=generation||call!=req)return;
            stopRequest();
            if(sameEditor())showFailure(regenerate,RequestFlow.deadline());else{invalidate();home();}
        };
        final long started=System.nanoTime();
        main.postDelayed(requestDeadline,RequestFlow.DEADLINE_MS);
        future=worker.submit(()->{
            try{
                String answer=RequestFlow.runFrom(action,(attempt,budget)->req.run(cfg,attempt,source,budget),
                    label->main.post(()->{if(token==generation&&sameEditor())progress.setText(label);}),started);
                main.post(()->{
                    if(token!=generation)return;
                    clearDeadline();call=null;future=null;
                    if(!sameEditor()){invalidate();home();return;}
                    manualRetryAt=0;
                    if(!versions.add(answer)){
                        // Do not discard existing alternatives or make the same result a new version.
                        toast("The provider returned an existing version.");
                    }
                    showResult();
                });
            }catch(InterruptedException stopped){Thread.currentThread().interrupt();}
            catch(Exception e){main.post(()->{
                if(token!=generation)return;
                clearDeadline();call=null;future=null;
                if(sameEditor())showFailure(regenerate,AiClient.classify(e));else{invalidate();home();}
            });}
        });
    }
    private void showFailure(boolean regenerate,AiClient.Failure error){
        if(error.retryAfterMillis>0){
            long now=SystemClock.elapsedRealtime();
            manualRetryAt=now+Math.min(error.retryAfterMillis,Long.MAX_VALUE-now);
        }
        base("Request failed",false);
        boolean retry=error.transientError||error.formatError;
        ui.line(panel,error.getMessage(),"Your draft has not changed."+
            (versions.hasResult()?" Your saved versions are still available.":""));
        if(retry)ui.pair(panel,ui.button(versions.hasResult()?"Back to result":"Cancel",false,this::returnAfterRequest),
            ui.button("Retry",true,()->launchRequest(regenerate)));
        else ui.add(panel,ui.button(versions.hasResult()?"Back to result":"Back to actions",false,this::returnAfterRequest));
        foot();
    }
    private void showResult(){
        String result=versions.selected();
        if(!sameEditor()||inputSource==null||result==null||currentAction==null)return;
        base(currentAction.title+" result",true);ui.add(panel,ui.small(currentAction.feedback?"Review learning feedback":"Review before replacing"));ui.gap(panel,8);
        ui.add(panel,ui.preview("ORIGINAL",inputSource,ui.colors.surface));ui.gap(panel,8);
        ui.add(panel,ui.preview(currentAction.feedback?"FEEDBACK":"SUGGESTED",result,ui.colors.success));ui.gap(panel,10);
        LinearLayout navigation=ui.row();
        TextView prev=ui.button("Previous",false,()->{if(replacement==null){versions.previous();showResult();}});
        TextView next=ui.button("Next",false,()->{if(replacement==null){versions.next();showResult();}});
        prev.setEnabled(replacement==null&&versions.hasPrevious());next.setEnabled(replacement==null&&versions.hasNext());
        prev.setAlpha(prev.isEnabled()?1f:.5f);next.setAlpha(next.isEnabled()?1f:.5f);
        ui.weight(navigation,prev);ui.gap(navigation,8);
        TextView position=ui.small(versions.position()+" of "+versions.size());
        position.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        navigation.addView(position);ui.gap(navigation,8);ui.weight(navigation,next);ui.add(panel,navigation);
        TextView again=ui.button("Regenerate",false,()->launchRequest(true));again.setEnabled(replacement==null&&versions.canAdd());
        again.setAlpha(again.isEnabled()?1f:.5f);ui.gap(panel,8);ui.add(panel,again);ui.gap(panel,8);
        if(!versions.canAdd())ui.add(panel,ui.small("This review holds up to "+Core.Versions.LIMIT+" versions."));
        LinearLayout r=ui.row();ui.weight(r,ui.button("Cancel",false,()->{invalidate();home();}));ui.gap(r,8);ui.weight(r,ui.button(currentAction.feedback?"Copy feedback":"Copy",false,this::copyResult));
        if(!currentAction.feedback&&original!=null&&!replaceBlocked){ui.gap(r,8);
            TextView replace=ui.button(replacement==null?"Replace":"Replacing…",true,this::replace);replace.setEnabled(replacement==null);ui.weight(r,replace);}
        ui.add(panel,r);ui.gap(panel,8);ui.add(panel,ui.small(currentAction.feedback?"Feedback is copied, never inserted automatically.":original==null?"This editor did not provide a complete snapshot. Copy the result instead.":replaceBlocked?"Replacement could not be verified. Check the draft or use Copy.":replacement!=null?"Waiting for the editor to confirm the replacement.":"Replace only if the original draft and selection still match."));foot();
    }
    private void copyResult(){
        String result=versions.selected();if(result==null||call!=null||!sameEditor())return;
        ((android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("AI result",result));toast("Copied");
    }
    private void replace(){
        String result=versions.selected();
        if(replacement!=null||replaceBlocked||call!=null||result==null||original==null||currentAction==null||currentAction.feedback||!sameEditor())return;
        InputConnection c=getCurrentInputConnection();Core.Draft expected=original;
        ReplaceFlow.Editor editor=new ReplaceFlow.Editor(){
            public boolean current(){return sameEditor()&&c==getCurrentInputConnection();}
            public Core.Draft snapshot(int maxText){return PromptIme.this.snapshot(maxText);}
            public boolean select(int start,int end){return c.setSelection(start,end);}
            public boolean commit(String text){return c.commitText(text,1);}
        };
        ReplaceFlow.Scheduler scheduler=new ReplaceFlow.Scheduler(){
            public long now(){return SystemClock.elapsedRealtime();}
            public void later(Runnable check,long delayMillis){main.postDelayed(check,delayMillis);}
        };
        replacement=new ReplaceFlow(editor,scheduler,expected,result,outcome->{
            replacement=null;
            if(!sameEditor())return;
            if(outcome==ReplaceFlow.Outcome.REPLACED){toast("Draft replaced · not sent");home();backKeyboard();return;}
            // A requested selection or a commit may already have reached the host.
            // Require a new action rather than issuing another write for this review.
            replaceBlocked=true;showResult();
            toast(outcome==ReplaceFlow.Outcome.CHANGED?"Draft changed or cannot be verified. Use Copy instead."
                :"Could not verify or replace the draft. Check it or use Copy instead.");
        });
        showResult();replacement.start();
    }
    private void snippets(){
        ui.add(panel,ui.small("Saved snippets · inserted locally, no AI request"));ui.gap(panel,8);
        TextView search=ui.button(query.isEmpty()?"Search snippets":query,false,()->{searchOpen=!searchOpen;home();});
        ui.pair(panel,search,ui.button("Manage",false,()->openApp("snippets")));
        ui.add(panel,ui.button("+ New snippet",false,()->openApp("new")));ui.gap(panel,8);
        LinearLayout results=ui.column();
        Runnable render=()->{
            search.setText(query.isEmpty()?"Search snippets":query);
            renderSnippets(results);
        };
        // Keep the search keys and header mounted while filtering only the result list.
        if(searchOpen){for(String letters:new String[]{"qwertyuiop","asdfghjkl","zxcvbnm"}){LinearLayout r=ui.row();
            for(char ch:letters.toCharArray()){ui.weight(r,ui.button(String.valueOf(ch),false,()->{query+=ch;render.run();}));}ui.add(panel,r);}
            ui.pair(panel,ui.button("Space",false,()->{query+=" ";render.run();}),ui.button("Clear",false,()->{query="";render.run();}));}
        ui.add(panel,results);render.run();
    }
    private void renderSnippets(LinearLayout results){
        results.removeAllViews();
        LinkedHashSet<String> cats=new LinkedHashSet<>();cats.add("All");cats.add("Favorites");
        List<SnippetCatalog.Snippet> entries;try{entries=store.snippets();}catch(RuntimeException e){ui.line(results,"Snippets unavailable","Saved snippets could not be read. Open the manager.");return;}
        for(SnippetCatalog.Snippet s:entries)if(!s.action&&!s.category.isEmpty())cats.add(s.category);
        if(!cats.contains(category))category="All";
        ui.add(results,ui.button("Category: "+category,false,()->{String[] a=cats.toArray(new String[0]);options("Category",a,i->{category=a[i];home();});}));ui.gap(results,8);
        boolean any=false;String normalized=query.toLowerCase(Locale.ROOT);
        for(SnippetCatalog.Snippet s:entries)if(!s.action&&s.matchesNormalized(normalized)&&(category.equals("All")||(category.equals("Favorites")?s.favorite:category.equals(s.category)))){
            any=true;ui.add(results,ui.card(s.title+(s.favorite?"  ★":""),s.body,ui.colors.surface,()->insert(s)));ui.gap(results,6);}
        if(!any)ui.add(results,ui.small("No matching snippets."));
    }
    private void insert(SnippetCatalog.Snippet s){
        InputConnection c=getCurrentInputConnection();if(!allowed()||c==null){toast("Cannot insert here.");return;}
        boolean inserted=false;try{inserted=c.commitText(s.body,1);}catch(RuntimeException refused){/* editor disconnected */}
        if(inserted){toast("Snippet inserted · not sent");backKeyboard();}else toast("Editor refused insertion.");
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
}
