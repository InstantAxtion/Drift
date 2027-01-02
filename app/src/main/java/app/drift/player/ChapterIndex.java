package app.drift.player;

import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Read only bounded, named chapters from the beginning of MKV and MP4 files.
 * The index is in memory and holds no media bytes once a probe completes. */
final class ChapterIndex {
    record Cue(long start,long end,boolean credits){}
    private record Chapter(long start,long end,String title){}
    private static final int LIMIT=1024*1024;
    private final Map<Uri,List<Cue>> cues=new LinkedHashMap<>();
    private final Runnable changed;
    ChapterIndex(Runnable changed){this.changed=changed;}
    synchronized List<Cue> get(Uri uri){return cues.getOrDefault(uri,Collections.emptyList());}
    synchronized Probe probe(Uri uri){return cues.containsKey(uri)?null:new Probe(uri);}
    private synchronized void save(Uri uri,List<Chapter> chapters){
        List<Cue> result=new ArrayList<>();
        for(int i=0;i<chapters.size();i++){
            Chapter ch=chapters.get(i);
            long next=i+1<chapters.size()?chapters.get(i+1).start:Long.MAX_VALUE;
            if(ch.start<0||ch.start>=next)return;
            long end=ch.end<0?next:Math.min(next,ch.end);
            if(end<=ch.start)continue;
            String title=ch.title.trim().toLowerCase(Locale.ROOT).replaceAll("[._ -]+"," ");
            boolean intro=title.matches("intro|opening|opening credits|opening titles|opening theme|title sequence|op");
            boolean credits=title.matches("credits|end credits|closing credits|ending credits|outro|end titles|ending theme|ed");
            if(intro&&end-ch.start<=600_000L||credits)result.add(new Cue(ch.start,end,credits));
        }
        if(result.isEmpty())return;
        if(cues.size()>=3)cues.remove(cues.keySet().iterator().next());
        cues.put(uri,Collections.unmodifiableList(result));
        changed.run();
    }

    final class Probe {
        private final Uri uri;
        private byte[] data=new byte[12];
        private int used,needed=12,nodes;
        Probe(Uri uri){this.uri=uri;}
        boolean feed(byte[] bytes,int offset,int count){
            int n=Math.min(count,LIMIT-used);
            if(used+n>data.length)data=Arrays.copyOf(data,Math.min(LIMIT,Math.max(used+n,data.length*2)));
            System.arraycopy(bytes,offset,data,used,n);
            used+=n;
            if(used<needed)return used>=LIMIT;
            nodes=0;
            try{
                if(number(0,4)==0x1a45dfa3L){
                    Box segment=element(0,LIMIT,0x18538067);
                    if(segment==null)return true;
                    Box chapters=element(segment.start,segment.end,0x1043a770);
                    if(chapters==null)return true;
                    require(chapters.end);
                    parseMatroska(chapters);
                }else if(number(4,4)==0x66747970L||number(4,4)==0x6d6f6f76L){
                    Box moov=atom(0,LIMIT,0x6d6f6f76);
                    if(moov==null)return true;
                    Box udta=atom(moov.start,moov.end,0x75647461);
                    if(udta==null)return true;
                    Box chapters=atom(udta.start,udta.end,0x6368706c);
                    if(chapters==null)return true;
                    require(chapters.end);
                    parseMp4(chapters);
                }
                return true;
            }catch(Incomplete missing){
                return needed>LIMIT||used>=LIMIT;
            }catch(RuntimeException malformed){
                // Optional metadata must never prevent the underlying stream playing.
                return true;
            }
        }
        private void require(int end){
            if(end>used){needed=end;throw new Incomplete();}
        }
        private long number(int start,int size){
            if(start<0||size<=0||size>8)throw new IllegalArgumentException();
            require(start+size);
            long value=0;
            for(int j=start;j<start+size;j++)value=(value<<8)|(data[j]&255);
            if(value<0)throw new IllegalArgumentException();
            return value;
        }
        private int width(int start){
            int first=(int)number(start,1);
            if(first==0)throw new IllegalArgumentException();
            return Integer.numberOfLeadingZeros(first)-23;
        }
        private Box element(int p,int end,int target){
            while(p<end){
                if(++nodes>4096)throw new IllegalArgumentException();
                int idWidth=width(p);
                if(idWidth>4)throw new IllegalArgumentException();
                long id=number(p,idWidth);
                p+=idWidth;
                int bytes=width(p);
                long size=number(p,bytes)&((1L<<(7*bytes))-1);
                p+=bytes;
                if(p>end||size>end-p&&id!=0x18538067)throw new IllegalArgumentException();
                int stop=p+(int)Math.min(size,end-p);
                if(id==target)return new Box(p,stop);
                if(id==0x1f43b675)break; // First cluster. Never scan the movie.
                p=stop;
            }
            return null;
        }
        private long ms(Box field){
            return field==null?-1:number(field.start,field.end-field.start)/1_000_000L;
        }
        private void parseMatroska(Box box){
            Box edition=element(box.start,box.end,0x45b9);
            if(edition==null||element(edition.end,box.end,0x45b9)!=null)return;
            List<Chapter> list=new ArrayList<>();
            int p=edition.start;
            while(p<edition.end){
                Box chapter=element(p,edition.end,0xb6);
                if(chapter==null)break;
                long start=ms(element(chapter.start,chapter.end,0x91));
                long end=ms(element(chapter.start,chapter.end,0x92));
                Box display=element(chapter.start,chapter.end,0x80);
                Box title=display==null?null:element(display.start,display.end,0x85);
                String name=title==null||title.end-title.start>100?"":new String(data,title.start,title.end-title.start,StandardCharsets.UTF_8);
                list.add(new Chapter(start,end,name));
                p=chapter.end;
            }
            save(uri,list);
        }
        private Box atom(int p,int end,long id){
            while(p+8<=end){
                if(++nodes>4096)throw new IllegalArgumentException();
                long size=number(p,4),name=number(p+4,4);
                int header=8;
                if(size==1){size=number(p+8,8);header=16;}
                if(size<header||size>end-p)return null;
                if(name==id)return new Box(p+header,p+(int)size);
                p+=(int)size;
            }
            return null;
        }
        private void parseMp4(Box box){
            int version=(int)number(box.start,1);
            if(version>1)return;
            int p=box.start+(version==1?8:4);
            int count=(int)number(p++,1);
            List<Chapter> list=new ArrayList<>();
            for(int i=0;i<count;i++){
                if(p+9>box.end)return;
                long start=number(p,8)/10_000L;
                p+=8;
                int length=(int)number(p++,1);
                if(p+length>box.end)return;
                list.add(new Chapter(start,-1,new String(data,p,length,StandardCharsets.UTF_8)));
                p+=length;
            }
            save(uri,list);
        }
    }
    private record Box(int start,int end){}
    private static final class Incomplete extends RuntimeException {}
}
