package io.promptkeyboard;

import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.time.format.DateTimeFormatter;
import javax.net.ssl.HttpsURLConnection;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.TimeUnit;

/** One HTTPS exchange. Retry policy is owned by RequestFlow. */
final class AiClient {
    static JSONObject part(String text)throws JSONException{return new JSONObject().put("text",text);}
    static JSONObject message(String role,String text)throws JSONException{return new JSONObject().put("role",role).put("content",text);}
    static String url(Core.Config c){
        if(c.provider==Core.Provider.GEMINI){
            String model=c.model.startsWith("models/")?c.model.substring(7):c.model;
            if(!model.matches("[a-zA-Z0-9._-]+"))throw new IllegalArgumentException("Invalid Gemini model");
            return c.endpoint+"/models/"+model+":generateContent";
        }
        return c.endpoint+"/chat/completions";
    }
    static JSONObject payload(Core.Config c, Core.Action action,String source)throws JSONException{
        if(c.provider==Core.Provider.GEMINI)return new JSONObject()
            .put("systemInstruction",new JSONObject().put("parts",new JSONArray().put(part(Core.system(action)))))
            .put("contents",new JSONArray().put(new JSONObject().put("role","user").put("parts",new JSONArray().put(part(source)))));
        JSONObject request=new JSONObject().put("model",c.model).put("messages",new JSONArray().put(message("system",Core.system(action))).put(message("user",source)));
        if(c.provider==Core.Provider.DEEPSEEK)request.put("reasoning_effort",c.reasoning.effort);
        return request;
    }
    static String parse(Core.Provider p,String response)throws JSONException,IOException{
        JSONObject root=new JSONObject(response);String result;
        if(p==Core.Provider.GEMINI){
            JSONObject feedback=root.optJSONObject("promptFeedback");
            if(feedback!=null&&!feedback.optString("blockReason").isEmpty())
                throw new Failure("Provider blocked the response.",false,false,0);
            JSONObject first=root.getJSONArray("candidates").getJSONObject(0);
            if("SAFETY".equals(first.optString("finishReason")))throw new Failure("Provider blocked the response.",false,false,0);
            if(!"STOP".equals(first.optString("finishReason","STOP")))throw new IOException("The provider did not return a complete answer.");
            JSONArray parts=first.getJSONObject("content").getJSONArray("parts");
            StringBuilder b=new StringBuilder();for(int i=0;i<parts.length();i++){JSONObject part=parts.getJSONObject(i);
                Object t=part.opt("text");if(!part.optBoolean("thought")&&t instanceof String)b.append((String)t);}
            result=b.toString();
        }else{
            JSONObject first=root.getJSONArray("choices").getJSONObject(0);
            if("content_filter".equals(first.optString("finish_reason"))||first.optJSONObject("message")!=null&&!first.optJSONObject("message").isNull("refusal"))throw new Failure("Provider blocked the response.",false,false,0);
            if(!"stop".equals(first.optString("finish_reason","stop")))throw new IOException("The provider did not return a complete answer.");
            Object content=first.getJSONObject("message").opt("content");
            result=content instanceof String?(String)content:"";
        }
        result=result.trim();if(result.isEmpty()||result.length()>Core.MAX_RESULT_TEXT)throw new IOException("Empty or oversized answer.");
        return result;
    }
    static final class Failure extends IOException {
        private static final long serialVersionUID=1L;
        final boolean transientError, formatError;
        final long retryAfterMillis;
        Failure(String message,boolean transientError,boolean formatError,long retryAfterMillis){
            super(message);this.transientError=transientError;this.formatError=formatError;
            this.retryAfterMillis=retryAfterMillis;
        }
    }
    static long retryAfter(String value,Instant now){
        if(value==null)return 0;
        String raw=value.trim();
        if(raw.matches("[0-9]+")){
            try{return Math.multiplyExact(Long.parseLong(raw),1000L);}
            catch(ArithmeticException|NumberFormatException ignored){return Long.MAX_VALUE;}
        }
        try{return Math.max(0,Duration.between(now,ZonedDateTime.parse(raw,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).toMillis());}
        catch(RuntimeException ignored){return 0;}
    }
    static Failure httpFailure(Core.Provider provider,int status,String after){
        if(provider==Core.Provider.GEMINI && status==404)
            return new Failure("Gemini model unavailable (HTTP 404). In AI providers, select an available model (recommended: "+provider.model+") and test the connection.",false,false,0);
        return httpFailure(status,after);
    }
    static Failure httpFailure(int status,String after){
        boolean transientError=status==429||status>=500&&status<=599;
        String reason;
        if(status==401||status==403)reason="Provider rejected the API key (HTTP "+status+").";
        else if(status==429)reason="Provider rate limit reached. Try again later.";
        else if(status==404)reason="Provider returned HTTP 404. Check the model and endpoint.";
        else if(status==400)reason="Provider returned HTTP 400. Check the model or input.";
        else reason="Provider returned HTTP "+status+".";
        return new Failure(reason,transientError,false,transientError?retryAfter(after,Instant.now()):0);
    }
    static Failure classify(Exception error){
        if(error instanceof Failure)return (Failure)error;
        if(error instanceof SocketTimeoutException)return new Failure("Connection timed out.",true,false,0);
        if(error instanceof javax.net.ssl.SSLException)return new Failure("Secure connection failed.",false,false,0);
        if(error instanceof IOException)return new Failure("Could not reach the provider. Check the connection and settings.",true,false,0);
        return new Failure("Could not start the request. Check the provider settings.",false,false,0);
    }
    static final class Call {
        private final AtomicBoolean cancelled=new AtomicBoolean();
        private volatile HttpsURLConnection connection;
        private static void disconnectQuietly(HttpsURLConnection c){
            try{c.disconnect();}catch(RuntimeException ignored){/* cleanup must not mask request result */}
        }
        // Mark cancellation on the caller thread before interrupting the worker. Disconnect can block.
        void cancelAsync(){
            if(!cancelled.compareAndSet(false,true))return;
            HttpsURLConnection c=connection;
            if(c!=null)new Thread(()->disconnectQuietly(c),"prompt-disconnect").start();
        }
        private long remaining(long deadline)throws IOException{
            if(cancelled.get()||Thread.currentThread().isInterrupted())throw new IOException("Cancelled.");
            long millis=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
            if(millis<=0)throw RequestFlow.deadline();
            return millis;
        }
        String run(Core.Config config,Core.Action action,String text)throws Exception{
            return run(config,action,text,RequestFlow.DEADLINE_MS);
        }
        String run(Core.Config config,Core.Action action,String text,long budgetMillis)throws Exception{
            if(budgetMillis<=0)throw RequestFlow.deadline();
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(Math.min(budgetMillis,RequestFlow.DEADLINE_MS));
            remaining(deadline);
            HttpsURLConnection c=(HttpsURLConnection)new URL(url(config)).openConnection();
            connection=c;
            try{
                long left=remaining(deadline);
                c.setInstanceFollowRedirects(false);c.setConnectTimeout((int)Math.min(15000,left));c.setReadTimeout((int)Math.min(30000,left));
                c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json; charset=utf-8");
                if(config.provider==Core.Provider.GEMINI)c.setRequestProperty("x-goog-api-key",config.key);
                else c.setRequestProperty("Authorization","Bearer "+config.key);
                byte[] body=payload(config,action,text).toString().getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(body.length);
                remaining(deadline);
                try(OutputStream out=c.getOutputStream()){out.write(body);}
                remaining(deadline);
                int status=c.getResponseCode();
                remaining(deadline);
                if(status<200||status>=300)throw httpFailure(config.provider,status,c.getHeaderField("Retry-After"));
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){byte[] chunk=new byte[4096];int n;
                    while((n=in.read(chunk))!=-1){remaining(deadline);
                        if(data.size()+n>1024*1024)throw new Failure("Response too large.",false,false,0);data.write(chunk,0,n);}}
                remaining(deadline);
                String result;
                try{result=parse(config.provider,new String(data.toByteArray(),StandardCharsets.UTF_8));}
                catch(Failure failure){throw failure;}
                catch(JSONException|IOException invalid){throw new Failure(safeError(invalid),false,true,0);}
                remaining(deadline);return result;
            }finally{connection=null;disconnectQuietly(c);}
        }
    }
    static String safeError(Exception e){
        if(e instanceof Failure)return e.getMessage();
        if(e instanceof java.net.SocketTimeoutException)return "Connection timed out.";
        if(e instanceof JSONException)return "The provider returned an unsupported or incomplete answer.";
        if(e instanceof javax.net.ssl.SSLException)return "Secure connection failed.";
        // Only show our own explicitly crafted messages; never expose URLs, keys, or raw provider payloads.
        String m=e.getMessage();
        if(m!=null&&(m.startsWith("Provider returned HTTP ")||m.startsWith("Provider rejected the API key")||
            m.equals("Provider rate limit reached. Try again later.")||m.equals("The provider did not return a complete answer.")||
            m.equals("Empty or oversized answer.")||m.equals("Response too large.")))return m;
        return "Could not reach the provider. Check the connection and settings.";
    }
}
