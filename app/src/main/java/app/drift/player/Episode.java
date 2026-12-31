package app.drift.player;

import android.net.Uri;
import java.util.Locale;
import java.util.regex.*;

/** Only a show name or an explicit IMDb series ID can reach the metadata lookup. */
record Episode(String show,String imdb,int year,int season,int number) {
    private static final Pattern ID=Pattern.compile("(tt\\d{7,10}):(\\d{1,3}):(\\d{1,4})");
    private static final Pattern MARKER=Pattern.compile(
            "(?i)(?:^|[\\s._\\-(\\[])(?:s(?:eason)?[ ._-]*(\\d{1,3})[ ._-]*e(?:p(?:isode)?)?[ ._-]*(\\d{1,4})|(\\d{1,3})x(\\d{1,4}))(?=$|[^\\p{L}\\d])");
    private static final Pattern YEAR=Pattern.compile("^(.+) ((?:19|20)\\d\\d)$");

    static Episode identify(Source source,String filename){
        // Do not examine query parameters. They can contain account or stream tokens.
        for(String segment:source.uri.getPathSegments()){
            Matcher id=ID.matcher(segment);
            if(id.matches()){
                int season=Integer.parseInt(id.group(2)),number=Integer.parseInt(id.group(3));
                if(season>0&&number>0)return new Episode("",id.group(1),0,season,number);
            }
        }
        Episode episode=parse(source.title);
        if(episode==null)episode=parse(source.uri.getLastPathSegment());
        if(episode==null)episode=parse(filename);
        return episode;
    }

    static String clean(String value){
        return value.replaceAll("[^\\p{L}\\p{N}]+"," ").trim().toLowerCase(Locale.ROOT);
    }

    static Episode parse(String filename){
        if(filename==null||filename.length()>512||filename.matches("(?s).*[\\\\/=?&#%\\p{Cntrl}].*"))return null;
        Matcher marker=MARKER.matcher(filename);
        if(!marker.find()||marker.start()==0)return null;
        int offset=marker.group(1)!=null?1:3;
        int season=Integer.parseInt(marker.group(offset)),number=Integer.parseInt(marker.group(offset+1));
        String name=clean(filename.substring(0,marker.start()).replaceFirst("^\\s*\\[[^\\]]{1,45}\\]\\s*",""));
        if(season==0||number==0||marker.find()||name.length()>90||name.isEmpty()
                ||name.matches("video|episode|unknown|stream|.*[a-z0-9]{24,}.*")
                ||name.matches(".*\\b(?:apikey|token|signature|password|auth)\\b.*"))return null;
        int year=0;
        Matcher dated=YEAR.matcher(name);
        if(dated.matches()){
            year=Integer.parseInt(dated.group(2));
            name=dated.group(1);
        }
        return new Episode(name,null,year,season,number);
    }
    boolean immediatelyFollows(Episode current){
        return !show.isEmpty()&&show.equals(current.show)&&year==current.year
                &&season==current.season&&number==current.number+1;
    }
}
