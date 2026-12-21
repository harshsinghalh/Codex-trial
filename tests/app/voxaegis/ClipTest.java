package app.voxaegis;

import java.io.*;
import org.vosk.Model;
public final class ClipTest {
    public static void main(String[] args)throws Exception{
        int[] totals=new int[3];
        try(Model m=new Model(args[0]);RandomAccessFile input=new RandomAccessFile(args[1],"r");
            FileOutputStream out=new FileOutputStream(args[2])){
            short[] data=new short[Filter.BLOCK];byte[] bytes=new byte[data.length*2];
            long[] cursor={0,0};
            try(Filter f=new Filter(m,Filter.WORDS,2400,(x,n)->{
                Wave.bytes(x,n,bytes);out.write(bytes,0,n*2);cursor[1]+=n;
            },(word,s,e,h,t,late)->{
                System.out.printf(java.util.Locale.ROOT,"EVENT %s %.3f %.3f KEEP %d %d CUT %.3f %.3f LEAD %.3f %s%n",
                    word,s/16000.,e/16000.,h/16,t/16,(s+h)/16000.,(e-t)/16000.,(s+h-cursor[1])/16000.,late?"LATE":"");
                totals[0]++;if(late)totals[1]++;
            })){
                int n;
                while((n=input.read(bytes))>0){
                    for(int i=0;i<n/2;i++)data[i]=(short)((bytes[2*i]&255)|(bytes[2*i+1]<<8));
                    cursor[0]+=n/2;f.accept(data,n/2);
                }
                f.finish();
            }
            if(cursor[0]!=cursor[1])throw new IOException("Tail truncated");
            System.out.println("SUMMARY matches "+totals[0]+" late "+totals[1]);
        }
    }
}
