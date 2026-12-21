package app.voxaegis;
import java.io.*;
import java.util.*;
import org.vosk.Model;
public class SelfTest{
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        short[] input=new short[1280];Arrays.fill(input,(short)12000);
        short[] saved=new short[128000];int[] pos={0},hits={0};
        try(Filter f=new Filter(null,"hell",2400,(block,n)->{
            System.arraycopy(block,0,saved,pos[0],n);pos[0]+=n;
        },(name,s,e,a,b,late)->{check(!late,"unexpected late detection");hits[0]++;})){
            for(int i=0;i<100;i++){
                f.accept(input,input.length);
                if(i==22||i==23)f.parse("{\"partial_result\":[{\"word\":\"hell\",\"start\":1.0,\"end\":1.4}]}",false);
                if(i==97)f.schedule("hell",120000,124000);
                if(i==29)check(pos[0]==0,"lookahead leaked");
            }
            f.finish();f.finish();
        }
        check(hits[0]==2&&pos[0]==128000,"events or length");
        for(int j=0;j<saved.length;j++){
            if(j<16500||j>21900&&j<120500||j>123500)check(saved[j]==12000,"edge clipped "+j);
            if(j>18200&&j<20200||j>121600&&j<122400)check(saved[j]==0,"center leaked "+j);
        }
        // Speech surrounded by 75 ms of padding on both sides.
        Arrays.fill(input,(short)0);
        short[] padded=new short[10*1280];int[] at={0};
        try(Filter f=new Filter(null,"hell",2400,(x,n)->{
            System.arraycopy(x,0,padded,at[0],n);
            at[0]+=n;
        },(name,s,e,a,b,late)->{})){
            for(int i=0;i<10;i++){
                for(int j=0;j<input.length;j++){
                    int k=i*1280+j;
                    input[j]=(short)(k>=3200&&k<9600?10000:0);
                }
                f.accept(input,1280);
            }
            f.schedule("hell",2000,10800); f.finish();
        }
        check(padded[3700]==10000&&padded[9100]==10000&&padded[6400]==0,"margins fell into silence");
        System.out.println("PCM, edge preservation, duplicate suppression, ring wrap and tail passed.");
        if(args.length==0)return;
        try(Model model=new Model(args[0]);RandomAccessFile file=new RandomAccessFile(args[1],"r")){
            int[] words={0},lateHits={0};
            file.seek(44);
            try(Filter f=new Filter(model,"one zero nine two three four five six eight",2400,(data,n)->{},
             (name,s,e,a,b,late)->{words[0]++;if(late)lateHits[0]++;})){
                while(file.getFilePointer()+2560<=file.length()){
                    for(int i=0;i<1280;i++)input[i]=Short.reverseBytes(file.readShort());
                    f.accept(input,input.length);
                }
                f.finish();
            }
            System.out.println("Vosk speech matches "+words[0]+" late "+lateHits[0]);
            check(words[0]>=3&&words[0]>lateHits[0],"missing streaming detections");
        }
    }
}
