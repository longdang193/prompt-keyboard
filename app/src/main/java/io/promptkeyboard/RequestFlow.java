package io.promptkeyboard;

import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/** Bounded, cancellable retry policy for one explicit user action. */
final class RequestFlow {
    static final int MAX_RETRIES=2;
    static final long DEADLINE_MS=45_000;
    interface Attempt { String run(Core.Action action,long remainingMillis)throws Exception; }
    interface Wait { void sleep(long millis)throws InterruptedException; }

    static String run(Core.Action action,Attempt send,Consumer<String> progress)throws Exception{
        return run(action,send,progress,Thread::sleep,System::nanoTime);
    }

    static String run(Core.Action action,Attempt send,Consumer<String> progress,Wait wait,LongSupplier clock)throws Exception{
        return runFrom(action,send,progress,wait,clock,clock.getAsLong());
    }
    static String runFrom(Core.Action action,Attempt send,Consumer<String> progress,long start)throws Exception{
        return runFrom(action,send,progress,Thread::sleep,System::nanoTime,start);
    }
    static String runFrom(Core.Action action,Attempt send,Consumer<String> progress,Wait wait,LongSupplier clock,long start)throws Exception{
        int retries=0;
        boolean correcting=false;
        for(;;){
            if(Thread.currentThread().isInterrupted())throw new InterruptedException();
            long budget=remaining(start,clock);
            if(budget<=0)throw deadline();
            Core.Action request=correcting?new Core.Action(action.title,
                action.instruction+" The earlier reply was incomplete or unreadable. Return one complete plain-text answer in the requested format.",action.feedback):action;
            try{
                String response=send.run(request,budget);
                if(remaining(start,clock)<=0)throw deadline();
                return response;
            }
            catch(InterruptedException stopped){throw stopped;}
            catch(Exception e){
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                AiClient.Failure f=AiClient.classify(e);
                if(remaining(start,clock)<=0){
                    if(f.retryAfterMillis>0)throw f;
                    throw deadline();
                }
                if(f.formatError&&!correcting){
                    correcting=true;
                    progress.accept("Correcting response format (1/1)…");
                    continue;
                }
                if(!f.transientError||retries==MAX_RETRIES)throw f;
                long delay=Math.max(700L<<retries,f.retryAfterMillis);
                if(delay>=remaining(start,clock)){
                    // Never retry before the provider's stated window.
                    throw new AiClient.Failure(f.getMessage(),true,false,f.retryAfterMillis);
                }
                retries++;
                progress.accept("Retrying ("+(retries+1)+"/"+(MAX_RETRIES+1)+")…");
                wait.sleep(delay);
            }
        }
    }
    private static long remaining(long start,LongSupplier clock){
        return DEADLINE_MS-TimeUnit.NANOSECONDS.toMillis(clock.getAsLong()-start);
    }
    static AiClient.Failure deadline(){return new AiClient.Failure("Request reached the 45-second deadline.",true,false,0);}
}
