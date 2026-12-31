package app.drift.player;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class VideoFiles {
    private static final Pattern EXTENSION=Pattern.compile("(?i)\\.(mkv|mp4|webm|avi|m4v|mov|flv|ts|m2ts|3gp|mpg|mpeg|ogv|wmv)$");

    static boolean videoName(String name){return name!=null&&EXTENSION.matcher(name).find();}
    static boolean playlist(String path,String type) {
        String p=path.toLowerCase(Locale.ROOT);
        String mime=type.toLowerCase(Locale.ROOT);
        return p.endsWith(".m3u8")||p.endsWith(".mpd")||p.endsWith(".m3u")
                ||p.endsWith(".ism/manifest")||mime.contains("mpegurl")||mime.contains("dash+xml");
    }
    static String filename(String title,String lastSegment,String mime) {
        String base=title.replaceAll("[\\p{Cntrl}\\p{Cf}\\\\/:*?\"<>|]+"," ").trim()
                .replaceFirst("^[. ]+","").replaceFirst("[. ]+$","");
        String ext;
        Matcher fromTitle=EXTENSION.matcher(base);
        Matcher fromPath=EXTENSION.matcher(lastSegment);
        if(fromTitle.find()) {
            ext=fromTitle.group();
            base=base.substring(0,fromTitle.start());
        } else if(fromPath.find()) ext=fromPath.group();
        else if(mime.contains("matroska")) ext=".mkv";
        else if(mime.contains("webm")) ext=".webm";
        else if(mime.contains("mp2t")) ext=".ts";
        else ext=".mp4";
        if(base.trim().isEmpty()) base="Video";
        int length=base.codePointCount(0,base.length());
        if(length>60) base=base.substring(0,base.offsetByCodePoints(0,60)).trim();
        return base+ext.toLowerCase(Locale.ROOT);
    }
    static long position(Object position) {
        try { return Math.max(0L,Long.parseLong(String.valueOf(position))); }
        catch(NumberFormatException ex) { return 0L; }
    }
}
