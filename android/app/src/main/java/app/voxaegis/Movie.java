package app.voxaegis;
import android.media.*;
import java.io.*;
import java.nio.ByteBuffer;

/** Combine screen-only AVC with the filtered mono WAV, using the source timeline. */
final class Movie {
    static void join(File picture,File wave,File dest)throws Exception{
        MediaExtractor source=new MediaExtractor();
        MediaCodec encoder=MediaCodec.createEncoderByType("audio/mp4a-latm");
        MediaMuxer mux=new MediaMuxer(dest.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        try(RandomAccessFile pcm=new RandomAccessFile(wave,"r")){
            pcm.seek(44);
            source.setDataSource(picture.getAbsolutePath());
            source.selectTrack(0);
            int video=mux.addTrack(source.getTrackFormat(0)),audio=-1;
            long origin=source.getSampleTime();
            if(origin<0)throw new IOException("No screen frames");
            MediaFormat format=MediaFormat.createAudioFormat("audio/mp4a-latm",16000,1);
            format.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            format.setInteger(MediaFormat.KEY_BIT_RATE,64000);
            encoder.configure(format,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();
            byte[] bytes=new byte[2048];
            ByteBuffer image=ByteBuffer.allocateDirect(4*1024*1024);
            MediaCodec.BufferInfo vi=new MediaCodec.BufferInfo(),ai=new MediaCodec.BufferInfo();
            boolean eof=false,finished=false;
            long samples=0,last=-1;
            long original=(pcm.length()-44)/2;
            int padding=4096,skip=0;
            // AAC-LC encodes 1024 samples per access unit. Give the encoder
            // enough silence to finish the very last consonant, then retain
            // only complete units covering the source timeline.
            long units=(original+1023)/1024,written=0;
            while(!finished){
                if(!eof){
                    int id=encoder.dequeueInputBuffer(10000);
                    if(id>=0){
                        ByteBuffer b=encoder.getInputBuffer(id);b.clear();
                        int n=pcm.read(bytes,0,Math.min(b.remaining(),bytes.length));
                        if(n<=0&&padding>0){
                            int count=Math.min(padding,Math.min(b.remaining(),bytes.length)/2);
                            n=count*2;padding-=count;
                            java.util.Arrays.fill(bytes,(byte)0);
                        }
                        if(n<=0)eof=true;else b.put(bytes,0,n);
                        encoder.queueInputBuffer(id,0,Math.max(0,n),samples*1000000/16000,eof?MediaCodec.BUFFER_FLAG_END_OF_STREAM:0);
                        if(n>0)samples+=n/2;
                    }
                }
                int id=encoder.dequeueOutputBuffer(ai,10000);
                if(id==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                    MediaFormat actual=encoder.getOutputFormat();
                    String codec=encoder.getName();
                    // Android's software AAC-LC encoder at 16 kHz can emit
                    // two priming units without declaring encoder-delay.
                    boolean stock="c2.android.aac.encoder".equals(codec)||"OMX.google.aac.encoder".equals(codec);
                    int priming=actual.getInteger(MediaFormat.KEY_ENCODER_DELAY,0);
                    skip=priming>0?priming/1024:stock?2:0;
                    android.util.Log.i("VoxMovie",codec+" reported "+priming+" skip "+skip);
                    actual.setInteger(MediaFormat.KEY_ENCODER_DELAY,Math.max(0,priming-skip*1024));
                    audio=mux.addTrack(actual);mux.start();
                }else if(id>=0){
                    finished=(ai.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;
                    if(audio>=0&&ai.size>0&&(ai.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){
                        if(skip>0)skip--;
                        else if(written<units){
                            ai.presentationTimeUs=written*64000L;
                            mux.writeSampleData(audio,encoder.getOutputBuffer(id),ai);
                            last=ai.presentationTimeUs;written++;
                        }
                    }
                    encoder.releaseOutputBuffer(id,false);
                    if(audio>=0){
                        while(source.getSampleTime()>=0&&(finished||source.getSampleTime()-origin<=last)){
                            image.clear();int n=source.readSampleData(image,0);if(n<0)break;
                            vi.set(0,n,source.getSampleTime()-origin,(source.getSampleFlags()&MediaExtractor.SAMPLE_FLAG_SYNC)!=0?MediaCodec.BUFFER_FLAG_KEY_FRAME:0);
                            mux.writeSampleData(video,image,vi);source.advance();
                        }
                    }
                }
            }
            if(last<0||written!=units)throw new IOException("Incomplete audio track.");
            mux.stop();
        }finally{encoder.release();source.release();mux.release();}
    }
}
