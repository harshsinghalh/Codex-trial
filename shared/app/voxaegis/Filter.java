package app.voxaegis;

import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;
import java.io.*;
import java.util.*;

/** Only rendered PCM leaves this buffer. All positions are source sample indices. */
public final class Filter implements AutoCloseable {
    public static final int RATE=16000, BLOCK=1280;
    public static final String WORDS="ass asshole assholes bastard bastards bitch bitches bullshit crap damn damned dick douchebag fuck fucked fucker fuckers fucking goddamn hell motherfucker piss pissed shit shitty";
    public interface Output { void write(short[] data, int n) throws Exception; }
    public interface Event { void cut(String masked, long start, long end, int head, int tail, boolean late); }
    private final int delay;
    private final Set<String> words = new HashSet<>();
    private final List<Cut> edits = new ArrayList<>();
    private final short[] ring = new short[65536], block = new short[BLOCK];
    private final Output output;
    private final Event event;
    private Recognizer decoder;
    private long received, played;
    private boolean ended;
    public volatile boolean mute;
    private double gain=1;
    private static final int FADE=80;
    static final class Cut {
        long start,end,a,b;

        Cut(long start,long end,long a,long b){this.start=start;this.end=end;this.a=a;this.b=b;}
    }
    public Filter(Model model, String list, int delayMs, Output output, Event event) throws Exception {
        if(delayMs<800||delayMs>3600||delayMs%80!=0)throw new IllegalArgumentException("Invalid delay");
        this.delay=delayMs*16;
        this.output=output;
        this.event=event;
        for(String w:list.trim().toLowerCase(Locale.ROOT).split("[\\s,;]+"))if(!w.isEmpty())words.add(w);
        if(words.isEmpty())throw new IOException("Please enter at least one word.");
        if(model!=null){
            decoder=new Recognizer(model,RATE);
            decoder.setWords(true);
            decoder.setPartialWords(true);
        }
    }
    public void accept(short[] input,int n)throws Exception{
        if(ended||n<=0||n>BLOCK)throw new IllegalStateException("Invalid audio block");
        for(int i=0;i<n;i++)ring[(int)(received++&65535)]=input[i];
        if(decoder!=null){
            boolean complete=decoder.acceptWaveForm(input,n);
            parse(complete?decoder.getResult():decoder.getPartialResult(),complete);
        }
        render(received-delay);
    }
    void parse(String json,boolean complete)throws Exception{
        JSONArray arr=new JSONObject(json).optJSONArray(complete?"result":"partial_result");
        if(arr==null)return;
        for(int i=0;i<arr.length();i++){
            JSONObject item=arr.getJSONObject(i);
            String w=item.getString("word").toLowerCase(Locale.ROOT);
            if(!words.contains(w))continue;
            long start=Math.round(item.getDouble("start")*RATE);
            long end=Math.min(received,Math.round(item.getDouble("end")*RATE));
            if(end-start<800||(!complete&&end>received-960))continue;
            schedule(w,start,end);
        }
    }
    private short sample(long t){return ring[(int)(t&65535)];}
    // A word timestamp can include a pause. Never spend the audible margin
    // on that pause. Find the first and last active 5 ms blocks relative to
    // the local peak. No changes outside the decoder's word interval.
    private long power(long p){
        long total=0;
        for(int j=0;j<80;j++){long v=sample(p+j);total+=v*v;}
        return total;
    }
    private long active(long boundary,int step,int length,long peak){
        int maxTrim=Math.min(2400,length*3/10);
        long gate=Math.max(80L*25*25,peak/1024);
        for(int i=0;i<maxTrim;i+=40){
            long p=boundary+(long)i*step;
            if(power(step==1?p:p-80)>=gate)return p;
        }
        // The whole search interval can be silence. Keep the full guard
        // after that interval so a soft initial or final phone isn't lost.
        return boundary+(long)maxTrim*step;
    }
    // Estimate a sound transition from energy and spectral change in adjacent 12 ms windows.
    private int margin(long base,int dir,int len,boolean hiss,boolean stop){
        // Plosives can have a separated release burst. On longer syllables
        // retain up to 100 ms before allowing the first fade to start.
        int lo=Math.min(len*26/100,stop?1600:hiss?1520:1280);
        int hi=Math.min(len*33/100,hiss?2176:1936);
        if(len<2200)return len*24/100;
        int goal=Math.min(hi*9/10,hiss?1840:1488),best=Math.max(lo,goal);
        double score=-1e6;
        for(int t=lo;t<=hi;t+=32){
            long at=base+dir*t;
            double e1=1024,e2=1024,h1=0,h2=0;
            int z1=0,z2=0;
            for(int j=-192;j<192;j++){
                double v=sample(at+j),p=sample(at+j-1),d=v-p;
                if(j<0){e1+=v*v;h1+=d*d;if(v*p<0)z1++;}
                else {e2+=v*v;h2+=d*d;if(v*p<0)z2++;}
            }
            double delta=Math.sqrt(h1/e1)-Math.sqrt(h2/e2);
            double dist=(t-goal)/(double)Math.max(288,hi-lo);
            double measure=.18*Math.abs(Math.log(e1/e2))+Math.abs(delta)+Math.abs(z1-z2)/96.0
                    +(hiss?.6*dir*delta:0)-.72*dist*dist;
            if(measure>score){score=measure;best=t;}
        }
        return best;
    }
    private long crossing(long t,int dir){
        for(int i=0;i<=40;i++){
            long j=t+dir*i;
            if(sample(j)*sample(j-1)<=0)return j;
        }
        return t;
    }
    void schedule(String w,long start,long end){
        if(end<played-5L*RATE)return;
        for(Cut c:edits)if(Math.min(end,c.end)-Math.max(start,c.start)>.45*Math.min(end-start,c.end-c.start))return;
        int len=(int)(end-start);
        if(len<=0)return;
        String name=w.length()>2?w.substring(0,1)+"••"+w.substring(w.length()-1):"••";
        if(end<=played){
            if(end>=received-5L*RATE)event.cut(name,start,end,0,0,true);
            edits.add(new Cut(start,end,0,0));return;
        }
        long peak=0;
        for(long p=start;p+80<=end;p+=80)peak=Math.max(peak,power(p));
        long first=active(start,1,len,peak),last=active(end,-1,len,peak);
        if(last-first<800){first=start;last=end;}
        int speech=(int)(last-first);
        long a=crossing(first+margin(first,1,speech,w.matches("^(sh|ch|f|s|z|th|j|h).*"),w.matches("^[bcdgkpt].*")),1);
        long b=crossing(last-margin(last,-1,speech,w.matches(".*(sh|ch|f|s|z|th|x)$"),false),-1);
        boolean late=a<played;
        a=Math.max(a,played);
        if(b<=a+FADE){
            edits.add(new Cut(start,end,0,0));
            event.cut(name,start,end,0,0,true);
            return;
        }
        edits.add(new Cut(start,end,a,b));
        event.cut(name,start,end,(int)(a-start),(int)(end-b),late);
    }
    private void render(long until)throws Exception{
        while(played<until){
            int n=(int)Math.min(BLOCK,until-played);
            for(int i=0;i<n;i++){
                long t=played+i;
                gain=mute?Math.max(0,gain-1.0/32):Math.min(1,gain+1.0/32);
                block[i]=(short)Math.round(sample(t)*gain);
            }
            for(Cut c:edits){
                long from=Math.max(c.a,played),to=Math.min(c.b,played+n);
                for(long j=from;j<to;j++){
                    int edge=(int)Math.min(j-c.a,c.b-j-1);
                    int i=(int)(j-played);
                    block[i]=edge>=FADE?0:(short)Math.round(block[i]*(.5+.5*Math.cos(Math.PI*edge/FADE)));
                }
            }
            output.write(block,n);
            played+=n;
            edits.removeIf(c->c.end<played-RATE*5L);
        }
    }
    public void finish()throws Exception{
        if(ended)return;
        ended=true;
        if(decoder!=null)parse(decoder.getFinalResult(),true);
        render(received);
    }
    public void close(){if(decoder!=null){decoder.close();decoder=null;}}
    public static int level(short[] samples,int n){
        double sum=0;
        for(int i=0;i<n;i++)sum+=(double)samples[i]*samples[i];
        return (int)Math.min(100,Math.sqrt(sum/Math.max(1,n))/72);
    }
}
