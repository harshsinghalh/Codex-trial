package app.voxaegis;
import java.io.*;
public final class Wave implements AutoCloseable{
    final RandomAccessFile f;
    private long total;
    private final byte[] buffer=new byte[Filter.BLOCK*2];
    public Wave(File file)throws IOException{
        f=new RandomAccessFile(file,"rw");f.setLength(0);
        f.writeBytes("RIFF");u32(0);f.writeBytes("WAVEfmt ");u32(16);
        u16(1);u16(1);u32(Filter.RATE);u32(Filter.RATE*2);u16(2);u16(16);
        f.writeBytes("data");u32(0);
    }
    void u16(int value)throws IOException{f.writeShort(Short.reverseBytes((short)value));}
    void u32(int value)throws IOException{f.writeInt(Integer.reverseBytes(value));}
    public static void bytes(short[] data,int n,byte[] buffer){
        for(int i=0;i<n;i++){buffer[i*2]=(byte)data[i];buffer[i*2+1]=(byte)(data[i]>>8);}
    }
    public void write(short[] data,int n)throws IOException{
        if(total>0xffff0000L)throw new IOException("WAV size limit reached.");
        bytes(data,n,buffer);f.write(buffer,0,n*2);total+=n*2;
    }
    public void close()throws IOException{
        try{f.seek(4);u32((int)total+36);f.seek(40);u32((int)total);f.getFD().sync();}finally{f.close();}
    }
}
