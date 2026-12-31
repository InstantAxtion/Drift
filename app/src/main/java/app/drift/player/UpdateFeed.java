package app.drift.player;

import android.content.Context;
import android.content.pm.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.regex.*;
import org.json.*;

/** Only fetch releases published for this app. URLs and credentials never come from release notes. */
final class UpdateFeed {
    static final String API="https://api.github.com/repos/InstantAxtion/Drift/";
    static final int MAX_APK=64*1024*1024;
    private static final String APK=BuildConfig.APK_NAME;
    static final Pattern PIN=Pattern.compile("https://github\\.com/InstantAxtion/Drift/raw/([a-f0-9]{40})/"+Pattern.quote(APK)+"\\)");
    static final class AccessDenied extends IOException {}
    static final class Invalid extends IOException {}
    static final class Release {
        final String name,commit;
        Release(String name,String commit){this.name=name;this.commit=commit;}
        String path(String filename){return "contents/"+filename+"?ref="+commit;}
    }

    static int compare(String a,String b) throws Invalid {
        String[] one=a.split("\\.",-1),two=b.split("\\.",-1);
        if(!a.matches("[0-9]{1,7}(\\.[0-9]{1,7}){1,2}")||
                !b.matches("[0-9]{1,7}(\\.[0-9]{1,7}){1,2}"))throw new Invalid();
        for(int i=0;i<3;i++){
            int left=i<one.length?Integer.parseInt(one[i]):0;
            int right=i<two.length?Integer.parseInt(two[i]):0;
            if(left!=right)return Integer.compare(left,right);
        }
        return 0;
    }
    static Release parse(String json,String installed) throws Invalid {
        try {
            JSONObject info=new JSONObject(json);
            if(info.getBoolean("draft")||info.getBoolean("prerelease"))return null;
            String tag=info.getString("tag_name");
            if(!tag.startsWith("v"))throw new Invalid();
            String name=tag.substring(1);
            if(compare(name,installed)<=0)return null;
            Matcher match=PIN.matcher(info.getString("body"));
            if(!match.find())throw new Invalid();
            return new Release(name,match.group(1));
        } catch(JSONException e){throw new Invalid();}
    }

    interface Connection {HttpURLConnection open(URL url) throws IOException;}
    private final String token;
    private final Connection connection;
    UpdateFeed(String token){this(token,url->(HttpURLConnection)url.openConnection());}
    UpdateFeed(String token,Connection connection){this.token=token;this.connection=connection;}
    Release latest() throws IOException {
        return parse(text("releases/latest",false,256*1024),BuildConfig.VERSION_NAME);
    }
    String download(Release release,File file) throws IOException {
        String line=text(release.path(APK+".sha256"),true,256).trim();
        if(!line.matches("[0-9a-f]{64} +"+Pattern.quote(APK)))throw new Invalid();
        try(FileOutputStream output=new FileOutputStream(file)){
            fetch(release.path(APK),true,output,MAX_APK);
        }
        return line.substring(0,64);
    }
    private String text(String path,boolean raw,int size) throws IOException {
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        fetch(path,raw,data,size);
        return data.toString("UTF-8");
    }
    private void fetch(String path,boolean raw,OutputStream out,int limit) throws IOException {
        HttpURLConnection conn=connection.open(new URL(API+path));
        try {
            conn.setConnectTimeout(12000);
            conn.setReadTimeout(30000);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setRequestProperty("User-Agent","Drift-Android/"+BuildConfig.VERSION_NAME);
            conn.setRequestProperty("Authorization","Bearer "+token);
            conn.setRequestProperty("Accept",raw?"application/vnd.github.raw+json":"application/vnd.github+json");
            int status=conn.getResponseCode();
            if(status==401||status==404||status==403)throw new AccessDenied();
            if(status!=200)throw new IOException();
            if(conn.getContentLengthLong()>limit)throw new Invalid();
            try(InputStream input=conn.getInputStream()){
                byte[] block=new byte[32*1024];
                for(int read;(read=input.read(block))!=-1;){
                    if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
                    if((limit-=read)<0)throw new Invalid();
                    out.write(block,0,read);
                }
            }
        } finally {conn.disconnect();}
    }
    static boolean matches(File file,String expected) throws IOException {
        MessageDigest digest;
        try {digest=MessageDigest.getInstance("SHA-256");}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
        try(InputStream in=new FileInputStream(file)){
            byte[] block=new byte[32*1024];
            for(int n;(n=in.read(block))!=-1;)digest.update(block,0,n);
        }
        StringBuilder hex=new StringBuilder();
        for(byte b:digest.digest())hex.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        return hex.toString().equals(expected);
    }
    @SuppressWarnings("deprecation")
    private static Signature[] signers(PackageInfo item){
        if(Build.VERSION.SDK_INT>=28)return item.signingInfo==null?null:item.signingInfo.getApkContentsSigners();
        return item.signatures;
    }
    @SuppressWarnings("deprecation")
    static boolean trusted(PackageInfo installed,PackageInfo next,String version) throws Invalid {
        if(next==null||!BuildConfig.APPLICATION_ID.equals(next.packageName)
                ||next.versionName==null||compare(version,next.versionName)!=0||compare(version,BuildConfig.VERSION_NAME)<=0)return false;
        if(Build.VERSION.SDK_INT>=28){
            if(next.getLongVersionCode()<=installed.getLongVersionCode())return false;
        } else if(next.versionCode<=installed.versionCode)return false;
        Signature[] a=signers(installed),b=signers(next);
        return a!=null&&b!=null&&a.length==1&&b.length==1&&a[0].equals(b[0]);
    }
    @SuppressWarnings("deprecation")
    static void verify(Context app,File file,String expected,String version) throws IOException {
        if(!matches(file,expected))throw new Invalid();
        PackageManager pm=app.getPackageManager();
        int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
        try {
            if(!trusted(pm.getPackageInfo(app.getPackageName(),flags),
                    pm.getPackageArchiveInfo(file.getAbsolutePath(),flags),version))throw new Invalid();
        } catch(PackageManager.NameNotFoundException e){throw new Invalid();}
    }
}
