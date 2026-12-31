package app.drift.player;

import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import org.json.*;

/** TorBox's device login, library and temporary download links. No account mutations. */
final class TorBoxApi {
    static final String ACCESS="torboxAccess";
    static final int PAGE=50;
    private static final String API="https://api.torbox.app/v1/api/";
    private static final int LIMIT=4*1024*1024;
    interface Exchange {
        JSONObject send(String path,String bearer,JSONObject body) throws IOException,JSONException;
    }
    private final Exchange exchange;
    TorBoxApi(){this(TorBoxApi::send);}
    TorBoxApi(Exchange exchange){this.exchange=exchange;}

    static boolean connected(Context app){return Settings.preferences(app).contains(ACCESS);}
    static String access(Context app) throws IOException {
        String encrypted=Settings.preferences(app).getString(ACCESS,null);
        if(encrypted==null)throw new IOException();
        try {return DeviceSecret.TORBOX.read(encrypted);}
        catch(GeneralSecurityException|RuntimeException unavailable){throw new IOException();}
    }

    static final class Login {
        final String device,code;
        final Uri page;
        final long intervalMs,expiresMs;
        Login(JSONObject data,String app) throws JSONException,IOException {
            device=data.getString("device_code");
            code=data.getString("code");
            if(!code.matches("[0-9]{6}")||device.isEmpty()||"null".equals(device)||device.length()>1024)
                throw new IOException();
            intervalMs=1000L*Math.max(3,data.optInt("interval",5));
            int seconds=data.optInt("expires_in",600);
            expiresMs=1000L*(seconds>0?Math.min(600,seconds):600);
            // Open only TorBox's verification page. The private device code stays in memory.
            Uri complete=Uri.parse(data.optString("verification_url_complete",""));
            if("https".equals(complete.getScheme())&&"torbox.app".equals(complete.getEncodedAuthority())
                    &&"/oauth/device".equals(complete.getEncodedPath())&&code.equals(complete.getQueryParameter("code")))
                page=complete;
            else page=Uri.parse("https://torbox.app/oauth/device").buildUpon()
                    .appendQueryParameter("app",app).appendQueryParameter("code",code).build();
        }
    }
    Login start() throws IOException,JSONException {
        String app=BuildConfig.FLAVOR.equals("standard")?"DriftPlayerTimer":"DriftPlayer";
        return new Login(ok(exchange.send("user/auth/device/start?app="+app,null,null)).getJSONObject("data"),app);
    }
    String authorize(Login login) throws IOException,JSONException {
        JSONObject response=exchange.send("user/auth/device/token",null,new JSONObject().put("device_code",login.device));
        if("DEVICE_CODE_NOT_USED".equals(response.optString("error")))return null;
        JSONObject data=ok(response).getJSONObject("data");
        String token=data.getString("access_token");
        if(!"bearer".equalsIgnoreCase(data.optString("token_type","Bearer"))
                ||!token.matches("[a-zA-Z0-9._~+/=-]{16,1024}"))throw new IOException();
        return token;
    }

    JSONArray list(String token,int offset) throws IOException,JSONException {
        String path="torrents/mylist?bypass_cache=true&files=true&limit="+PAGE+"&offset="+offset;
        return ok(exchange.send(path,token,null)).getJSONArray("data");
    }
    JSONObject item(String token,long id) throws IOException,JSONException {
        return ok(exchange.send("torrents/myitem?files=true&id="+id,token,null)).getJSONObject("data");
    }
    Uri link(String token,long torrent,long file) throws IOException,JSONException {
        if(torrent<=0||file<0)throw new IOException();
        // TorBox requires the token in this request only. Never hand the permalink
        // to Media3, a browser, DownloadManager, the caller or watch history.
        String path="torrents/requestdl?torrent_id="+torrent+"&file_id="+file+"&redirect=false&token="+Uri.encode(token);
        String link=ok(exchange.send(path,null,null)).getString("data");
        Uri uri=Uri.parse(link);
        if(!Source.web(uri)||!"https".equals(uri.getScheme())||"api.torbox.app".equalsIgnoreCase(uri.getHost())
                ||Uri.decode(link).contains(token))throw new IOException();
        return uri;
    }

    private static JSONObject ok(JSONObject json) throws IOException {
        if(!json.optBoolean("success"))throw new IOException();
        return json;
    }
    private static JSONObject send(String path,String bearer,JSONObject body) throws IOException,JSONException {
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
        HttpURLConnection http=(HttpURLConnection)new URL(API+path).openConnection();
        http.setConnectTimeout(6000);
        http.setReadTimeout(9000);
        http.setUseCaches(false);
        http.setInstanceFollowRedirects(false);
        http.setRequestProperty("Accept","application/json");
        http.setRequestProperty("User-Agent","DriftPlayer/"+BuildConfig.VERSION_NAME);
        if(bearer!=null)http.setRequestProperty("Authorization","Bearer "+bearer);
        try {
            if(body!=null){
                http.setRequestMethod("POST");
                http.setDoOutput(true);
                http.setRequestProperty("Content-Type","application/json");
                byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
                http.setFixedLengthStreamingMode(bytes.length);
                try(OutputStream stream=http.getOutputStream()){stream.write(bytes);}
            }
            int status=http.getResponseCode();
            boolean waiting=status==400&&body!=null;
            if((status!=200&&!waiting)||http.getContentLengthLong()>LIMIT)throw new IOException();
            try(InputStream in=waiting?http.getErrorStream():http.getInputStream();
                ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                if(in==null)throw new IOException();
                byte[] buffer=new byte[16384];
                for(int n;(n=in.read(buffer))!=-1;){
                    if(Thread.currentThread().isInterrupted()||bytes.size()+n>LIMIT)throw new IOException();
                    bytes.write(buffer,0,n);
                }
                JSONObject response=new JSONObject(bytes.toString(StandardCharsets.UTF_8.name()));
                if(waiting&&!"DEVICE_CODE_NOT_USED".equals(response.optString("error")))throw new IOException();
                return response;
            }
        } catch(IOException|JSONException|RuntimeException unavailable){
            // Transport exceptions can include the private request URL.
            throw new IOException("TorBox request unavailable");
        } finally {http.disconnect();}
    }
}
