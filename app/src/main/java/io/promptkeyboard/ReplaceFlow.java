package io.promptkeyboard;

import java.util.function.Consumer;

/** A single explicit Replace. Selection/commit acknowledgements are not proof of editor state. */
final class ReplaceFlow {
    static final long WAIT_MS=1000, CHECK_MS=50, MAX_CALLBACK_DELAY_MS=5000;
    interface Editor {
        boolean current();
        Core.Draft snapshot(int maxText);
        boolean select(int start,int end);
        boolean commit(String text);
    }
    interface Scheduler {
        long now();
        void later(Runnable check,long delayMillis);
    }
    enum Outcome { REPLACED, CHANGED, UNVERIFIED, COMMIT_UNCERTAIN }
    private final Editor editor;
    private final Scheduler scheduler;
    private final Core.Draft original, target;
    private final String result, updatedText;
    private final Consumer<Outcome> done;
    private long deadline;
    private boolean finished, started, commitAttempted;

    ReplaceFlow(Editor editor,Scheduler scheduler,Core.Draft original,String result,Consumer<Outcome> done){
        this.editor=editor;this.scheduler=scheduler;this.original=original;this.result=result;this.done=done;
        target=new Core.Draft(original.text,original.replaceStart(),original.replaceEnd());
        updatedText=original.text.substring(0,target.start)+result+original.text.substring(target.end);
    }
    void start(){
        if(started||finished)return;
        started=true;
        Core.Draft now=read(Core.MAX_TEXT);
        if(!current()||!original.matches(now)){finish(Outcome.CHANGED);return;}
        if(target.matches(now)){commit();return;}
        deadline=scheduler.now()+WAIT_MS;
        // Web editors can apply setSelection asynchronously. Do not select or query
        // inside a batch that suppresses editor state updates.
        try{if(!editor.select(target.start,target.end)){finish(Outcome.UNVERIFIED);return;}}
        catch(RuntimeException refused){finish(Outcome.UNVERIFIED);return;}
        checkSelection();
    }
    private void checkSelection(){
        if(finished)return;
        if(!current()){finish(Outcome.CHANGED);return;}
        Core.Draft now=read(Core.MAX_TEXT);
        if(!current()){finish(Outcome.CHANGED);return;}
        // A remote snapshot itself may take longer than the wait budget.
        // If a read already in flight proves the exact current range, use it;
        // the budget bounds starting more reads, not discarding confirmed state.
        if(target.matches(now)){commit();return;}
        // Only the unchanged original caret or an incomplete, unverifiable read can
        // be a pending selection. A different verified selection/draft is a conflict.
        if(now!=null&&!original.matches(now)){finish(Outcome.CHANGED);return;}
        waitOrFinish(this::checkSelection,Outcome.UNVERIFIED);
    }
    private void commit(){
        if(finished||commitAttempted)return;
        if(!current()){finish(Outcome.CHANGED);return;}
        commitAttempted=true;
        // A commit acknowledgement only means the request was accepted. Never retry
        // a write: a late success could otherwise insert the replacement twice.
        try{if(!editor.commit(result)){finish(Outcome.COMMIT_UNCERTAIN);return;}}
        catch(RuntimeException refused){finish(Outcome.COMMIT_UNCERTAIN);return;}
        deadline=scheduler.now()+WAIT_MS;
        checkCommit();
    }
    private void checkCommit(){
        if(finished)return;
        if(!current()){finish(Outcome.COMMIT_UNCERTAIN);return;}
        Core.Draft now=read(Math.max(Core.MAX_TEXT,updatedText.length()));
        if(!current()){finish(Outcome.COMMIT_UNCERTAIN);return;}
        if(now!=null&&updatedText.equals(now.text)){finish(Outcome.REPLACED);return;}
        if(now!=null&&!target.matches(now)&&!original.matches(now)){finish(Outcome.COMMIT_UNCERTAIN);return;}
        waitOrFinish(this::checkCommit,Outcome.COMMIT_UNCERTAIN);
    }
    private void waitOrFinish(Runnable check,Outcome timeout){
        long left=deadline-scheduler.now();
        if(left<=0)finish(timeout);else scheduler.later(()->{
            if(finished)return;
            // The main thread can deliver a previously scheduled read late.
            // Permit that final read, but never start another after the budget.
            // A severely delayed callback cannot authorize an edit.
            if(scheduler.now()>deadline+MAX_CALLBACK_DELAY_MS)finish(timeout);else check.run();
        },Math.min(CHECK_MS,left));
    }
    private Core.Draft read(int limit){
        if(!current())return null;
        try{return editor.snapshot(limit);}catch(RuntimeException refused){return null;}
    }
    private boolean current(){return !finished&&editor.current();}
    private void finish(Outcome outcome){if(!finished){finished=true;done.accept(outcome);}}
    /** No later callbacks can read or mutate after the editor or UI is invalidated. */
    void cancel(){finished=true;}
}
