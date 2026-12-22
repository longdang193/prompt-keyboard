package io.promptkeyboard;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Explicit, anonymous latest-release lookup. Never downloads or installs software itself. */
final class ReleaseUpdate {
    static final String REPOSITORY="https://github.com/longdang193/prompt-keyboard";
    static final String RELEASES=REPOSITORY+"/releases";
    static final String LATEST_API="https://api.github.com/repos/longdang193/prompt-keyboard/releases/latest";
    static final long DEADLINE_MS=15_000;
    private static final int MAX_BYTES=256*1024;
    private static final String VERSION="(?:0|[1-9][0-9]{0,8})\\.(?:0|[1-9][0-9]{0,8})\\.(?:0|[1-9][0-9]{0,8})";

    static final class Version implements Comparable<Version> {
        final String text;
        final int major,minor,patch;
        private Version(String text){
            this.text=text;String[] parts=text.split("\\.");
            major=Integer.parseInt(parts[0]);minor=Integer.parseInt(parts[1]);patch=Integer.parseInt(parts[2]);
        }
        static Version parse(String value){
            if(value==null)throw new IllegalArgumentException("Invalid release version.");
            String version=value.startsWith("v")?value.substring(1):value;
            if(!version.matches(VERSION))throw new IllegalArgumentException("Invalid release version.");
            return new Version(version);
        }
        @Override public int compareTo(Version other){
            int result=Integer.compare(major,other.major);
            if(result==0)result=Integer.compare(minor,other.minor);
            return result==0?Integer.compare(patch,other.patch):result;
        }
    }

    static final class Result {
        final String version,releaseUrl,downloadUrl;
        final int comparison;
        Result(String version,int comparison,String releaseUrl,String downloadUrl){
            this.version=version;this.comparison=comparison;this.releaseUrl=releaseUrl;this.downloadUrl=downloadUrl;
        }
        boolean newer(){return comparison>0;}
        boolean canDownload(){return newer()&&downloadUrl!=null;}
        String summary(){
            if(comparison<0)return "Your installed version is newer than the latest published release ("+version+").";
            if(comparison==0)return "You’re up to date (version "+version+").";
            if(downloadUrl==null)return "Version "+version+" is available, but its APK isn’t listed. Open the release page.";
            return "Version "+version+" is available. Download the APK to update.";
        }
    }

    static Result parse(String installed,String json)throws JSONException{
        Version current=Version.parse(installed);JSONObject release=new JSONObject(json);
        if(release.optBoolean("draft",true)||release.optBoolean("prerelease",true))throw new IllegalArgumentException("Not a public stable release.");
        String tag=release.getString("tag_name");
        Version latest=Version.parse(tag);
        String releaseUrl=RELEASES+"/tag/"+tag;
        String apk="PromptKeyboard-"+latest.text+".apk";
        String expected=RELEASES+"/download/"+tag+"/"+apk;
        JSONArray assets=release.optJSONArray("assets");
        String direct=null;
        if(assets!=null)for(int i=0;i<assets.length();i++){
            JSONObject asset=assets.optJSONObject(i);
            if(asset!=null&&apk.equals(asset.optString("name"))&&"uploaded".equals(asset.optString("state"))
                &&asset.optLong("size",0)>0&&expected.equals(asset.optString("browser_download_url"))){
                direct=expected;break;
            }
        }
        return new Result(latest.text,latest.compareTo(current),releaseUrl,direct);
    }

    static final class Failure extends IOException {
        private static final long serialVersionUID=1L;
        Failure(String message){super(message);}
    }
    static Failure httpFailure(int status){
        if(status==404)return new Failure("No published release found (HTTP 404).");
        if(status==403||status==429)return new Failure("GitHub did not accept the update check. Try again later.");
        return new Failure("Update check failed (HTTP "+status+"). Try again later.");
    }
    static String safeError(Exception error){
        if(error instanceof Failure)return error.getMessage();
        if(error instanceof SocketTimeoutException)return "Update check timed out. Try again.";
        if(error instanceof JSONException||error instanceof IllegalArgumentException)return "Could not read the latest release information.";
        return "Could not reach GitHub. Check your connection and try again.";
    }

    static final class Call {
        private final AtomicBoolean cancelled=new AtomicBoolean();
        private volatile HttpsURLConnection connection;
        void cancelAsync(){
            if(!cancelled.compareAndSet(false,true))return;
            HttpsURLConnection c=connection;
            if(c!=null)new Thread(()->disconnect(c),"update-disconnect").start();
        }
        private static void disconnect(HttpsURLConnection c){try{c.disconnect();}catch(RuntimeException ignored){}}
        private long remaining(long deadline)throws IOException{
            if(cancelled.get()||Thread.currentThread().isInterrupted())throw new Failure("Update check cancelled.");
            long millis=TimeUnit.NANOSECONDS.toMillis(deadline-System.nanoTime());
            if(millis<=0)throw new Failure("Update check timed out. Try again.");
            return millis;
        }
        Result check(String installed,long budgetMillis)throws Exception{
            Version.parse(installed);
            if(budgetMillis<=0)throw new Failure("Update check timed out. Try again.");
            long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(Math.min(DEADLINE_MS,budgetMillis));
            remaining(deadline);
            HttpsURLConnection c=(HttpsURLConnection)new URL(LATEST_API).openConnection();connection=c;
            try{
                long budget=remaining(deadline);
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout((int)Math.min(5000,budget));c.setReadTimeout((int)Math.min(8000,budget));
                c.setRequestMethod("GET");c.setRequestProperty("Accept","application/vnd.github+json");
                c.setRequestProperty("User-Agent","PromptKeyboard");
                c.setRequestProperty("X-GitHub-Api-Version","2022-11-28");
                remaining(deadline);
                int status=c.getResponseCode();remaining(deadline);
                if(status!=200)throw httpFailure(status);
                ByteArrayOutputStream data=new ByteArrayOutputStream();
                try(InputStream in=c.getInputStream()){
                    byte[] chunk=new byte[4096];int n;
                    while((n=in.read(chunk))!=-1){
                        remaining(deadline);
                        if(data.size()+n>MAX_BYTES)throw new Failure("Release information is too large.");
                        data.write(chunk,0,n);
                    }
                }
                remaining(deadline);
                Result result=parse(installed,new String(data.toByteArray(),StandardCharsets.UTF_8));
                remaining(deadline);return result;
            }finally{connection=null;disconnect(c);}
        }
    }
    private ReleaseUpdate(){}
}
