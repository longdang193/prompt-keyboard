package io.promptkeyboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/** Deterministic async InputConnection analogue; no device, clock sleeps, or provider. */
public class ReplaceFlowTests {
    private static int passed;
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);passed++;System.out.println("PASS "+label);}
    private static final String ORIGINAL="one old three";
    private static final String RESULT="new";
    private static final class Clock implements ReplaceFlow.Scheduler {
        static final class Task {final long at;final Runnable action;Task(long at,Runnable action){this.at=at;this.action=action;}}
        long now;
        final PriorityQueue<Task> queue=new PriorityQueue<>(Comparator.comparingLong(t->t.at));
        public long now(){return now;}
        public void later(Runnable action,long delay){queue.add(new Task(now+delay,action));}
        void advance(long until){while(!queue.isEmpty()&&queue.peek().at<=until){Task t=queue.remove();now=t.at;t.action.run();}now=until;}
        void drain(){advance(now+2000);check(queue.isEmpty(),"bounded callbacks complete");}
        void runLate(long at){Task t=queue.remove();now=at;t.action.run();}
    }
    private static final class Editor implements ReplaceFlow.Editor {
        final Clock clock;String text=ORIGINAL;int start=endOfOriginal(),end=start;
        int selects,commits,reads;boolean active=true,acceptSelect=true,acceptCommit=true,noSelection,noCommit,throwCommit,throwSelect;
        int selectionDelay,commitDelay,readingDelayAfterSelection;long unreadableUntil=-1;String writeOverride=null;
        Editor(Clock clock){this.clock=clock;}
        static int endOfOriginal(){return ORIGINAL.length();}
        public boolean current(){return active;}
        public Core.Draft snapshot(int maxText){reads++;if(selects>0&&commits==0&&readingDelayAfterSelection>0)clock.now+=readingDelayAfterSelection;if(clock.now()<unreadableUntil)return null;
            return Core.Draft.fromExtracted(text,0,-1,text.length(),start,end,maxText);}
        public boolean select(int lo,int hi){selects++;if(throwSelect)throw new IllegalStateException();if(!acceptSelect)return false;
            Runnable change=()->{start=lo;end=hi;};if(!noSelection){if(selectionDelay>0)clock.later(change,selectionDelay);else change.run();}return true;}
        public boolean commit(String result){commits++;if(throwCommit)throw new IllegalStateException();if(!acceptCommit)return false;
            Runnable change=()->{text=writeOverride!=null?writeOverride:text.substring(0,start)+result+text.substring(end);start=end=Math.min(text.length(),start+result.length());};
            if(!noCommit){if(commitDelay>0)clock.later(change,commitDelay);else change.run();}return true;}
    }
    private static final class Case {
        final Clock clock=new Clock();final Editor editor=new Editor(clock);final List<ReplaceFlow.Outcome> outcomes=new ArrayList<>();ReplaceFlow flow;
        void start(){start(editor.snapshot(Core.MAX_TEXT),RESULT);}
        void start(Core.Draft original,String result){flow=new ReplaceFlow(editor,clock,original,result,outcomes::add);flow.start();}
        void verify(ReplaceFlow.Outcome expected,int commits,String text,String label){clock.drain();check(outcomes.equals(List.of(expected))&&editor.commits==commits&&editor.text.equals(text),label);}
    }
    public static void main(String[] args){
        Case c=new Case();c.editor.selectionDelay=120;c.editor.commitDelay=100;c.start();
        check(c.editor.selects==1&&c.editor.commits==0&&c.outcomes.isEmpty(),"async selection acknowledgement is not proof");
        c.clock.advance(149);check(c.editor.commits==0&&c.outcomes.isEmpty(),"wait for verified entire range");
        c.clock.advance(150);check(c.editor.commits==1&&c.outcomes.isEmpty(),"commit exactly once after selection proof; wait for text proof");
        c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"async selection and commit succeed");
        c=new Case();c.editor.start=4;c.editor.end=7;c.start();c.verify(ReplaceFlow.Outcome.REPLACED,1,"one new three","preselected phrase leaves surrounding text untouched");check(c.editor.selects==0,"already valid selection avoids reselect");
        c=new Case();c.editor.start=c.editor.end=5;c.start();c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"caret in middle still replaces whole draft");
        c=new Case();c.editor.selectionDelay=100;c.start();c.editor.unreadableUntil=150;c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"transient contradictory extract retries reads only");check(c.editor.selects==1,"selection never retried");
        c=new Case();c.editor.readingDelayAfterSelection=1500;c.start();c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"verified in-flight snapshot remains valid when slow IPC exceeds retry budget");
        c=new Case();c.editor.noSelection=true;c.start();c.editor.start=0;c.editor.end=ORIGINAL.length();c.clock.runLate(1500);c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"late scheduled read may still confirm selection without scheduling more reads");
        c=new Case();c.editor.noSelection=true;c.start();c.editor.start=0;c.editor.end=ORIGINAL.length();c.clock.runLate(7000);c.verify(ReplaceFlow.Outcome.UNVERIFIED,0,ORIGINAL,"severely delayed callback cannot commit");
        c=new Case();c.editor.noSelection=true;c.start();c.verify(ReplaceFlow.Outcome.UNVERIFIED,0,ORIGINAL,"selection timeout never commits");
        c=new Case();c.editor.selectionDelay=100;c.start();c.editor.start=c.editor.end=1;c.verify(ReplaceFlow.Outcome.CHANGED,0,ORIGINAL,"different verified selection aborts");
        c=new Case();c.editor.noSelection=true;c.start();c.editor.text="changed draft";c.verify(ReplaceFlow.Outcome.CHANGED,0,"changed draft","changed text during settlement aborts");
        c=new Case();c.editor.noSelection=true;c.start();c.editor.active=false;c.verify(ReplaceFlow.Outcome.CHANGED,0,ORIGINAL,"different editor aborts");
        c=new Case();c.editor.noSelection=true;c.start();c.flow.cancel();int reads=c.editor.reads;c.clock.drain();check(c.editor.commits==0&&c.editor.reads==reads&&c.outcomes.isEmpty(),"cancelled replacement performs no delayed reads or writes");
        c=new Case();Core.Draft old=c.editor.snapshot(Core.MAX_TEXT);c.editor.text="changed draft";c.editor.start=c.editor.end=0;c.start(old,RESULT);c.verify(ReplaceFlow.Outcome.CHANGED,0,"changed draft","initial draft change prevents selection");check(c.editor.selects==0,"changed draft never selected");
        c=new Case();c.editor.acceptSelect=false;c.start();c.verify(ReplaceFlow.Outcome.UNVERIFIED,0,ORIGINAL,"selection refusal cannot commit");
        c=new Case();c.editor.throwSelect=true;c.start();c.verify(ReplaceFlow.Outcome.UNVERIFIED,0,ORIGINAL,"selection exception cannot commit");
        c=new Case();c.editor.noCommit=true;c.start();c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,ORIGINAL,"accepted no-op commit cannot report success and is never retried");
        c=new Case();c.editor.commitDelay=1500;c.start();c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,RESULT,"late commit never triggers duplicate write");
        c=new Case();c.editor.acceptCommit=false;c.start();c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,ORIGINAL,"commit refusal reported as uncertain");
        c=new Case();c.editor.throwCommit=true;c.start();c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,ORIGINAL,"commit exception reported as uncertain");
        c=new Case();c.editor.writeOverride="other editor text";c.start();c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,"other editor text","different resulting text is not success or overwritten again");
        c=new Case();c.editor.commitDelay=100;c.start();c.editor.active=false;c.verify(ReplaceFlow.Outcome.COMMIT_UNCERTAIN,1,RESULT,"editor invalidation after commit cannot report success or retry");
        c=new Case();String large="x".repeat(Core.MAX_RESULT_TEXT);c.start(c.editor.snapshot(Core.MAX_TEXT),large);c.verify(ReplaceFlow.Outcome.REPLACED,1,large,"bounded post-commit snapshot supports larger result");
        check(Core.Draft.fromExtracted(large,0,-1,large.length(),0,0)==null,"initial draft still limited to MAX_TEXT");
        c=new Case();c.editor.selectionDelay=100;c.start();c.flow.start();c.verify(ReplaceFlow.Outcome.REPLACED,1,RESULT,"same review cannot dispatch twice");check(c.editor.selects==1,"duplicate start cannot select twice");
        System.out.println("REPLACEMENT TESTS PASSED: "+passed);
    }
}
