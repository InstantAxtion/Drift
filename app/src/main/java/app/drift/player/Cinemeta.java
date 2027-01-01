package app.drift.player;

import android.net.Uri;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import org.json.*;

/** Public Stremio series metadata only. No stream requests or account access. */
final class Cinemeta {
    private static final String BASE="https://v3-cinemeta.strem.io/";
    private static final int MAX_BYTES=3*1024*1024;
    interface Fetch {JSONObject get(String path) throws IOException,JSONException;}

    static Episode next(Episode current,Fetch fetch,Instant now) throws IOException,JSONException {
        String id=current.imdb();
        if(id==null){
            JSONArray results=fetch.get("catalog/series/top/search="+Uri.encode(current.show())+".json").getJSONArray("metas");
            for(int i=0;i<results.length();i++){
                JSONObject hit=results.optJSONObject(i);
                if(hit==null||!"series".equals(hit.optString("type"))
                        ||!Episode.clean(hit.optString("name")).equals(current.show()))continue;
                if(current.year()!=0&&!hit.optString("releaseInfo").startsWith(""+current.year()))continue;
                String match=hit.optString("id");
                if(!match.matches("tt\\d{7,10}"))continue;
                if(id!=null&&!id.equals(match))return null;
                id=match;
            }
        }
        if(id==null||!id.matches("tt\\d{7,10}")||Thread.currentThread().isInterrupted())return null;
        JSONObject series=fetch.get("meta/series/"+id+".json").getJSONObject("meta");
        if(!id.equals(series.optString("id"))||!"series".equals(series.optString("type")))return null;
        JSONArray videos=series.getJSONArray("videos");
        boolean found=false;
        int season=current.season(),episode=current.number(),nextSeason=Integer.MAX_VALUE,nextNumber=Integer.MAX_VALUE;
        JSONObject candidate=null;
        for(int i=0;i<videos.length();i++){
            JSONObject video=videos.optJSONObject(i);
            if(video==null)continue;
            int s=video.optInt("season",0),n=video.optInt("episode",video.optInt("number",0));
            if(s<season||n<1||!(id+":"+s+":"+n).equals(video.optString("id")))continue;
            if(s==season&&n==episode)found=true;
            if(s==season&&n<=episode)continue;
            if(s<nextSeason||s==nextSeason&&n<nextNumber){
                candidate=video;nextSeason=s;nextNumber=n;
            }
        }
        if(!found||candidate==null)return null;
        // Never skip a missing or unaired episode, or guess that a new season exists.
        if(!(nextSeason==season&&nextNumber==episode+1||nextSeason==season+1&&nextNumber==1))return null;
        try {
            if(Instant.parse(candidate.optString("released")).isAfter(now))return null;
        } catch(DateTimeParseException unknown){return null;}
        return new Episode(current.show(),id,current.year(),nextSeason,nextNumber);
    }

    static JSONObject fetch(String path) throws IOException,JSONException {
        return fetchPublic(new URL(BASE+path));
    }

    static JSONObject fetchPublic(URL url) throws IOException,JSONException {
        HttpURLConnection connection=(HttpURLConnection)url.openConnection();
        connection.setConnectTimeout(4500);
        connection.setReadTimeout(6000);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Accept","application/json");
        try {
            if(connection.getResponseCode()!=200||connection.getContentLengthLong()>MAX_BYTES)
                throw new IOException("Series metadata unavailable");
            try(InputStream input=connection.getInputStream(); ByteArrayOutputStream data=new ByteArrayOutputStream()){
                byte[] buffer=new byte[16384];
                for(int n;(n=input.read(buffer))!=-1;){
                    if(Thread.currentThread().isInterrupted()||data.size()+n>MAX_BYTES)throw new IOException();
                    data.write(buffer,0,n);
                }
                return new JSONObject(data.toString(StandardCharsets.UTF_8.name()));
            }
        } finally {connection.disconnect();}
    }
}
