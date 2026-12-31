package io.promptkeyboard;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.text.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private Ui ui;private Store store;private LinearLayout root,body;private EditText demo;private String demoText="Ich warte für dich.";
    private final ThreadPoolExecutor worker=(ThreadPoolExecutor)Executors.newFixedThreadPool(2);
    private final Handler main=new Handler(Looper.getMainLooper());
    private AiClient.Call testCall;private Future<?> testFuture;private Runnable testDeadline;private long screenGeneration=0;
    private ReleaseUpdate.Call updateCall;private Future<?> updateFuture;private Runnable updateDeadline;
    @Override public void onCreate(Bundle b){super.onCreate(b);store=new Store(this);route(getIntent());}
    @Override public void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);route(i);}
    @Override public void onDestroy(){cancelWork();worker.shutdownNow();super.onDestroy();}
    private void route(Intent i){String page=i.getStringExtra("page");if("settings".equals(page))providers();else if("snippets".equals(page))manager();else if("new".equals(page))edit(null);else home();}
    private void clearTest(){
        if(testDeadline!=null){main.removeCallbacks(testDeadline);testDeadline=null;}
        testCall=null;testFuture=null;
    }
    private void cancelTest(){
        screenGeneration++;
        if(testCall!=null)testCall.cancelAsync();
        if(testFuture!=null){testFuture.cancel(true);worker.purge();}
        clearTest();
    }
    private void clearUpdate(){
        if(updateDeadline!=null){main.removeCallbacks(updateDeadline);updateDeadline=null;}
        updateCall=null;updateFuture=null;
    }
    private void cancelWork(){
        cancelTest();
        if(updateCall!=null)updateCall.cancelAsync();
        if(updateFuture!=null){updateFuture.cancel(true);worker.purge();}
        clearUpdate();
    }
    private void base(String title,String subtitle){
        cancelWork();ui=new Ui(this,store.appearance());
        ScrollView scroll=new ScrollView(ui.c);scroll.setFillViewport(true);scroll.setBackgroundColor(ui.colors.bg);
        root=ui.column();LinearLayout header=ui.column();header.setBackgroundColor(ui.colors.surface);
        header.setPadding(ui.dp(16),ui.dp(16),ui.dp(16),ui.dp(16));ui.add(header,ui.text(title,24,ui.colors.text,true));ui.gap(header,6);ui.add(header,ui.small(subtitle));ui.add(root,header);
        body=ui.column();body.setPadding(ui.dp(16),ui.dp(16),ui.dp(16),ui.dp(24));ui.add(root,body);scroll.addView(root);setContentView(scroll);ui.styleBars(getWindow(),true);
        if(Build.VERSION.SDK_INT>=35)scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;});
    }
    private void home(){
        base("Prompt Keyboard","A small companion for your regular Android keyboard.");
        ui.add(body,ui.small("GET STARTED"));ui.gap(body,8);
        ui.add(body,ui.card("1. Enable Prompt Keyboard","Open Android keyboard settings and enable Prompt Keyboard.",ui.colors.surface,()->startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))));ui.gap(body,8);
        ui.add(body,ui.card("2. Switch keyboards","Choose Prompt Keyboard when you want an AI action or snippet.",ui.colors.surface,()->((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker()));ui.gap(body,12);
        ui.pair(body,ui.button("AI providers",true,this::providers),ui.button("Manage snippets",false,this::manager));
        ui.pair(body,ui.button("Appearance · "+store.appearance().label,false,()->{
            if(demo!=null)demoText=demo.getText().toString();
            appearance(this::home);
        }),ui.button("App updates",false,()->{
            if(demo!=null)demoText=demo.getText().toString();
            updates(this::home);
        }));
        ui.add(body,ui.small("TRY IT HERE · This draft is not sent anywhere unless you choose an AI action."));
        demo=ui.field("Type a test draft",demoText,false,true);ui.gap(body,8);ui.add(body,demo);ui.gap(body,8);
        ui.add(body,ui.button("Focus draft & choose keyboard",false,()->{demo.requestFocus();((InputMethodManager)getSystemService(INPUT_METHOD_SERVICE)).showInputMethodPicker();}));
        ui.gap(body,12);ui.line(body,"Private by design","Snippets and keys stay on your device. AI actions explicitly send selected text or the complete draft to your configured provider. No automatic sending.");
    }
    private void providers(){
        base("AI providers","Select the provider for AI actions.");
        ui.add(body,ui.small("ACTIVE PROVIDER · "+store.active().label));ui.gap(body,8);
        for(Core.Provider v:Core.Provider.values()){
            String desc=v==Core.Provider.OPENAI?"Use your own OpenAI API key.":v==Core.Provider.GEMINI?"Use your own Google Gemini API key.":v==Core.Provider.DEEPSEEK?"Use your own DeepSeek API key, with adjustable reasoning effort.":"Use an HTTPS OpenAI-compatible endpoint, e.g. 9Router.";
            ui.add(body,ui.card(v.label,desc,ui.colors.surface,()->configure(v)));ui.gap(body,10);
        }
        ui.pair(body,ui.button("Appearance · "+store.appearance().label,false,()->appearance(this::providers)),
            ui.button("App updates",false,()->updates(this::providers)));
        ui.add(body,ui.button(getIntent().hasExtra("page")?"Back to keyboard":"Back",false,()->{if(getIntent().hasExtra("page"))finish();else home();}));
    }
    private void appearance(Runnable back){
        base("Appearance","Applies to Prompt Keyboard and its companion app.");
        Appearance.Mode selected=store.appearance();
        for(Appearance.Mode mode:Appearance.Mode.values()){
            boolean active=mode==selected;
            ui.add(body,ui.card(mode.label+(active?" · selected":""),mode.description,
                active?ui.colors.selected:ui.colors.surface,()->{
                    if(store.appearance()!=mode){store.saveAppearance(mode);appearance(back);}
                }));ui.gap(body,8);
        }
        ui.add(body,ui.button("Back",false,back));
    }
    private String installedVersion(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}
        catch(Exception e){return null;}
    }
    private void openRelease(String url){
        try{startActivity(new Intent(Intent.ACTION_VIEW,android.net.Uri.parse(url)));}
        catch(ActivityNotFoundException e){Toast.makeText(this,"No browser available.",Toast.LENGTH_SHORT).show();}
    }
    private void updates(Runnable back){
        base("App updates","Check the latest public GitHub release.");
        String installed=installedVersion();
        ui.line(body,"Installed version",installed==null?"Unknown":installed);
        ui.add(body,ui.small("Checks only when requested. No API key, drafts or saved snippets are sent."));ui.gap(body,8);
        TextView status=ui.small("Check to see whether a newer version is available.");ui.add(body,status);ui.gap(body,8);
        LinearLayout result=ui.column();ui.add(body,result);
        TextView check=ui.button("Check for updates",true,()->{});
        check.setOnClickListener(v->{
            if(updateCall!=null)return;
            result.removeAllViews();status.setText("Checking GitHub…");check.setEnabled(false);check.setAlpha(.5f);
            final long token=++screenGeneration,started=System.nanoTime();
            ReleaseUpdate.Call req=new ReleaseUpdate.Call();updateCall=req;
            Runnable enable=()->{check.setEnabled(true);check.setAlpha(1f);};
            updateDeadline=()->{if(token==screenGeneration&&updateCall==req){
                cancelWork();status.setText("Update check timed out. Try again.");enable.run();
            }};
            main.postDelayed(updateDeadline,ReleaseUpdate.DEADLINE_MS);
            updateFuture=worker.submit(()->{
                try{
                    long budget=ReleaseUpdate.DEADLINE_MS-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
                    ReleaseUpdate.Result found=req.check(installed,budget);
                    main.post(()->{if(token!=screenGeneration)return;clearUpdate();enable.run();status.setText(found.summary());
                        if(found.canDownload()){
                            ui.add(result,ui.button("Download APK",true,()->openRelease(found.downloadUrl)));ui.gap(result,8);
                            ui.add(result,ui.small("Open the downloaded APK and confirm the update in Android. Keep the existing app installed."));ui.gap(result,8);
                        }
                        ui.add(result,ui.button("View release notes",false,()->openRelease(found.releaseUrl)));ui.gap(result,8);
                    });
                }catch(Exception e){main.post(()->{if(token==screenGeneration){
                    clearUpdate();enable.run();status.setText(ReleaseUpdate.safeError(e));
                }});}
            });
        });
        try{ReleaseUpdate.Version.parse(installed);}catch(IllegalArgumentException ex){
            check.setEnabled(false);check.setAlpha(.5f);status.setText("The installed version could not be compared. View releases instead.");
        }
        ui.add(body,check);ui.gap(body,8);
        ui.add(body,ui.button("View all releases",false,()->openRelease(ReleaseUpdate.RELEASES)));ui.gap(body,8);
        ui.add(body,ui.button("Back",false,back));
    }
    private void configure(Core.Provider provider){
        base("Settings","Simple configuration. No account needed.");ui.add(body,ui.small("AI PROVIDER"));ui.gap(body,8);
        ui.add(body,ui.card("Provider (tap to change)",provider.label,ui.colors.surface,this::providers));ui.gap(body,10);
        EditText endpoint=ui.field("https://api.example.com/v1",store.endpoint(provider),false,false);
        endpoint.setEnabled(provider==Core.Provider.COMPATIBLE);if(provider==Core.Provider.COMPATIBLE)ui.labeled(body,"Endpoint",endpoint);
        EditText model=ui.field("Your chosen model",store.model(provider),false,false);ui.labeled(body,"Model",model);
        if(provider==Core.Provider.GEMINI){
            ui.add(body,ui.small("Recommended: "+provider.model+". The former Gemini 2.5 Flash default is migrated automatically."));ui.gap(body,8);
        }
        final Core.Reasoning[] reasoning={store.reasoning(provider)};
        if(provider==Core.Provider.DEEPSEEK){
            ui.add(body,ui.small("Current models: deepseek-flash, deepseek-v4-pro."));ui.gap(body,8);
            ui.pair(body,ui.button("Flash",false,()->model.setText(provider.model)),
                ui.button("V4 Pro",false,()->model.setText("deepseek-v4-pro")));
            ui.add(body,ui.small("Thinking / reasoning effort"));ui.gap(body,4);
            Core.Reasoning[] choices=Core.Reasoning.values();
            String[] labels=Arrays.stream(choices).map(value->value.label).toArray(String[]::new);
            TextView select=ui.button(reasoning[0].label,false,()->{});
            select.setOnClickListener(v->new AlertDialog.Builder(ui.c).setTitle("Thinking / reasoning effort")
                .setSingleChoiceItems(labels,reasoning[0].ordinal(),(dialog,index)->{
                    reasoning[0]=choices[index];select.setText(reasoning[0].label);dialog.dismiss();
                }).setNegativeButton("Cancel",null).show());
            ui.add(body,select);ui.gap(body,8);
            ui.add(body,ui.small("Higher thinking can take longer and may use more quota."));ui.gap(body,12);
        }
        boolean saved=store.p.contains(provider.name()+".secret");
        EditText key=ui.field(saved?"Saved key • enter to replace":"Enter API key","",true,false);ui.labeled(body,"API key",key);
        TextView status=ui.small("");ui.add(body,status);
        java.util.function.Supplier<Core.Config> read=()->{
            try{String k=key.getText().toString().trim();if(k.isEmpty())k=store.key(provider);
                Core.Config config=new Core.Config(provider,endpoint.getText().toString(),model.getText().toString(),k,reasoning[0]);
                if(!config.model.equals(model.getText().toString()))model.setText(config.model);
                return config;}
            catch(IllegalArgumentException ex){status.setText(ex.getMessage());return null;}
            catch(Exception e){status.setText("Saved key unavailable. Enter a new key.");return null;}
        };
        ui.pair(body,ui.button("Test connection",true,()->{
            Core.Config config=read.get();if(config==null)return;cancelTest();long token=screenGeneration;
            status.setText("Testing with a short sample request…");AiClient.Call req=new AiClient.Call();testCall=req;
            final long started=System.nanoTime();
            testDeadline=()->{if(token==screenGeneration&&testCall==req){cancelTest();status.setText("Connection test timed out.");}};
            main.postDelayed(testDeadline,RequestFlow.DEADLINE_MS);
            testFuture=worker.submit(()->{try{
                    long budget=RequestFlow.DEADLINE_MS-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);
                    req.run(config,new Core.Action("Connection test","Reply with OK only.",false),"Hello",budget);
                    main.post(()->{if(token==screenGeneration){clearTest();status.setText("Connection successful.");}});}
                catch(Exception e){main.post(()->{if(token==screenGeneration){clearTest();status.setText(AiClient.safeError(e));}});}});
        }),ui.button("Save provider",true,()->{
            Core.Config config=read.get();if(config==null)return;
            try{store.save(config);key.setText("");Toast.makeText(this,"Provider saved",Toast.LENGTH_SHORT).show();if(getIntent().hasExtra("page"))finish();else providers();}
            catch(Exception ex){status.setText("Could not save credentials securely.");}
        }));
        if(saved){ui.add(body,ui.button("Remove saved key",false,()->new AlertDialog.Builder(ui.c).setTitle("Remove saved key?")
            .setMessage("This provider will require a new key.").setNegativeButton("Cancel",null).setPositiveButton("Remove",(d,w)->{store.clearKey(provider);configure(provider);}).show()));ui.gap(body,8);}
        ui.add(body,ui.small("Keys saved locally with Android Keystore encryption. Never included in snippets or logs."));ui.gap(body,14);
        ui.add(body,ui.small("BEHAVIOR"));ui.gap(body,8);
        ui.line(body,"Review before replace","Enabled · confirm every replacement");
        ui.line(body,"German learning","Copy feedback only for learning / writing / explanation actions.");
        ui.add(body,ui.button("Back to keyboard",false,()->{if(getIntent().hasExtra("page"))finish();else home();}));
    }
    private void manager(){
        base("Snippets","Save once, insert anywhere. Store custom AI instructions here too.");
        EditText search=ui.field("Search all snippets","",false,false);ui.add(body,search);ui.gap(body,10);
        ui.add(body,ui.button("+ New snippet",true,()->edit(null)));ui.gap(body,10);
        LinearLayout items=ui.column();ui.add(body,items);
        Runnable render=()->{
            items.removeAllViews();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);
            List<SnippetCatalog.Snippet> entries;try{entries=store.sortedSnippets();}catch(RuntimeException e){ui.add(items,ui.small("Saved snippets could not be read."));return;}
            for(SnippetCatalog.Snippet s:entries)if(s.matchesNormalized(q)){ui.add(items,ui.card((s.favorite?"★ ":"")+s.title+(s.action?" · AI action":""),s.category+" · "+s.body,ui.colors.surface,()->edit(s)));ui.gap(items,8);}
            if(items.getChildCount()==0)ui.add(items,ui.small("No matching snippets."));
        };
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int b,int c){render.run();}public void afterTextChanged(Editable e){}});
        render.run();ui.add(body,ui.button("Back",false,()->{if(getIntent().hasExtra("page"))finish();else home();}));
    }
    private void edit(SnippetCatalog.Snippet existing){
        base(existing==null?"New snippet":"Edit snippet","Your snippet stays on this device.");
        EditText title=ui.field("Title",existing==null?"":existing.title,false,false);
        EditText category=ui.field("Category",existing==null?"":existing.category,false,false);
        EditText content=ui.field("Snippet or instruction",existing==null?"":existing.body,false,true);
        ui.labeled(body,"Title",title);ui.labeled(body,"Category",category);ui.labeled(body,"Text",content);
        CheckBox favorite=ui.checkBox("Favorite",existing!=null&&existing.favorite);ui.add(body,favorite);
        CheckBox action=ui.checkBox("Use as a custom AI action",existing!=null&&existing.action);ui.add(body,action);ui.gap(body,10);
        TextView error=ui.small("");ui.add(body,error);
        ui.pair(body,ui.button("Cancel",false,this::manager),ui.button("Save snippet",true,()->{
            String t=title.getText().toString().trim(),c=category.getText().toString().trim(),b=content.getText().toString();
            if(t.isEmpty()||b.trim().isEmpty()||t.length()>100||c.length()>80||b.length()>Core.MAX_TEXT){error.setText("Enter a title and text within the allowed length.");return;}
            try{store.saveSnippet(new SnippetCatalog.Snippet(existing==null?UUID.randomUUID().toString():existing.id,t,c,b,favorite.isChecked(),action.isChecked()));manager();}
            catch(RuntimeException e){error.setText("Could not save snippet.");}
        }));
        if(existing!=null)ui.add(body,ui.button("Delete snippet",false,()->new AlertDialog.Builder(ui.c).setTitle("Delete snippet?").setMessage(existing.title)
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{store.deleteSnippet(existing.id);manager();}).show()));
    }
}
