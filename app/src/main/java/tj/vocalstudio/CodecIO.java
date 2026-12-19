package tj.vocalstudio;
import android.content.Context;
import android.net.Uri;
import android.media.*;
import java.io.*;
import java.nio.*;

final class CodecIO {
 static void decode(Context c,Uri uri,File dst,Progress progress) throws Exception {
  MediaExtractor ex=new MediaExtractor(); MediaCodec dec=null; File raw=new File(dst.getPath()+".raw");
  try {ex.setDataSource(c,uri,null); int track=-1; MediaFormat fmt=null;
   for(int i=0;i<ex.getTrackCount();i++){MediaFormat f=ex.getTrackFormat(i);if(f.getString(MediaFormat.KEY_MIME).startsWith("audio/")){track=i;fmt=f;break;}}
   if(track<0)throw new IOException("Нет звуковой дорожки"); ex.selectTrack(track);
   int rate=fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE),ch=fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT),enc=AudioFormat.ENCODING_PCM_16BIT;
   if(ch>2)throw new IOException("Поддерживаются моно и стерео");
   long duration=fmt.containsKey(MediaFormat.KEY_DURATION)?fmt.getLong(MediaFormat.KEY_DURATION):0;
   String mime=fmt.getString(MediaFormat.KEY_MIME);
   if("audio/raw".equals(mime)){
    enc=fmt.containsKey(MediaFormat.KEY_PCM_ENCODING)?fmt.getInteger(MediaFormat.KEY_PCM_ENCODING):2;
    if(ch<1||ch>2||(enc!=2&&enc!=4&&enc!=3))throw new IOException("Неподдерживаемый формат WAV PCM");
    ByteBuffer b=ByteBuffer.allocateDirect(1024*1024).order(ByteOrder.LITTLE_ENDIAN);
    try(OutputStream out=new BufferedOutputStream(new FileOutputStream(raw),65536)){
     while(true){b.clear();int n=ex.readSampleData(b,0);if(n<0)break;b.position(0);b.limit(n);int unit=enc==4?4:enc==3?1:2;while(b.remaining()>=unit*ch){short l=readSample(b,enc);short r=ch==1?l:readSample(b,enc);Pcm.put(out,l);Pcm.put(out,r);}if(duration>0)progress.update((int)Math.min(60,Math.max(0,ex.getSampleTime()*60/duration)));ex.advance();}
    }if(raw.length()==0)throw new IOException("Пустая дорожка");Pcm.resample(raw,dst,rate,x->progress.update(60+x*40/100));return;
   }
   dec=MediaCodec.createDecoderByType(mime);dec.configure(fmt,null,null,0);dec.start();
   boolean inEnd=false,outEnd=false; MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();long last=System.nanoTime();
   try(OutputStream out=new BufferedOutputStream(new FileOutputStream(raw),65536)){
    while(!outEnd){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();
     if(!inEnd){int i=dec.dequeueInputBuffer(10000);if(i>=0){ByteBuffer b=dec.getInputBuffer(i);b.clear();int n=ex.readSampleData(b,0);if(n<0){dec.queueInputBuffer(i,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inEnd=true;}else{dec.queueInputBuffer(i,0,n,ex.getSampleTime(),0);if(duration>0)progress.update((int)Math.min(60,Math.max(0,ex.getSampleTime()*60/duration)));ex.advance();}last=System.nanoTime();}}
     int o=dec.dequeueOutputBuffer(info,10000);if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){MediaFormat f=dec.getOutputFormat();rate=f.getInteger(MediaFormat.KEY_SAMPLE_RATE);ch=f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);enc=f.containsKey(MediaFormat.KEY_PCM_ENCODING)?f.getInteger(MediaFormat.KEY_PCM_ENCODING):AudioFormat.ENCODING_PCM_16BIT;if(ch<1||ch>2||(enc!=2&&enc!=4))throw new IOException("Неподдерживаемый PCM");}
     else if(o>=0){ByteBuffer b=dec.getOutputBuffer(o).order(ByteOrder.LITTLE_ENDIAN);b.position(info.offset);b.limit(info.offset+info.size);int unit=enc==4?4:2;while(b.remaining()>=unit*ch){short l=enc==4?Dsp.pcm(b.getFloat()):b.getShort();short r=ch==1?l:(enc==4?Dsp.pcm(b.getFloat()):b.getShort());Pcm.put(out,l);Pcm.put(out,r);}outEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;dec.releaseOutputBuffer(o,false);last=System.nanoTime();}
     if(System.nanoTime()-last>15000000000L)throw new IOException("Декодер не отвечает");
    }
   }
   if(raw.length()==0)throw new IOException("Пустая дорожка");Pcm.resample(raw,dst,rate,x->progress.update(60+x*40/100));
  }finally{if(dec!=null)dec.release();ex.release();raw.delete();}
 }
 static short readSample(ByteBuffer b,int enc){return enc==4?Dsp.pcm(b.getFloat()):enc==3?(short)(((b.get()&255)-128)*256):b.getShort();}
 interface Progress{void update(int p);}
 static void render(File music,File voice,long origin,Dsp.Settings settings,File dst,boolean wav,Progress progress)throws Exception{
  try(Pcm.Mix mix=new Pcm.Mix(music,voice,origin,settings.shift)){
   mix.prepareMaster(settings,p->progress.update(p/3),()->false);
   if(wav){try(OutputStream out=new BufferedOutputStream(new FileOutputStream(dst),65536)){Pcm.wavHeader(out,mix.frames*4);short[] b=new short[2048];for(long p=0;p<mix.frames;){int n=(int)Math.min(1024,mix.frames-p);mix.block(p,n,b,settings);for(int i=0;i<n*2;i++)Pcm.put(out,b[i]);p+=n;progress.update((settings.master?33:0)+(int)(p*(settings.master?67:100)/Math.max(1,mix.frames)));}}return;}
   MediaCodec codec=MediaCodec.createEncoderByType("audio/mp4a-latm");MediaMuxer mux=null;boolean started=false;int track=-1;
   try{MediaFormat f=MediaFormat.createAudioFormat("audio/mp4a-latm",48000,2);f.setInteger(MediaFormat.KEY_AAC_PROFILE,MediaCodecInfo.CodecProfileLevel.AACObjectLC);f.setInteger(MediaFormat.KEY_BIT_RATE,256000);codec.configure(f,null,null,MediaCodec.CONFIGURE_FLAG_ENCODE);codec.start();mux=new MediaMuxer(dst.getAbsolutePath(),MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);short[] data=new short[2048];long pos=0,last=System.nanoTime();boolean inputEnd=false,outputEnd=false;MediaCodec.BufferInfo info=new MediaCodec.BufferInfo();
    while(!outputEnd){if(!inputEnd){int i=codec.dequeueInputBuffer(10000);if(i>=0){ByteBuffer b=codec.getInputBuffer(i).order(ByteOrder.LITTLE_ENDIAN);b.clear();int n=(int)Math.min(Math.min(1024,b.remaining()/4),mix.frames-pos);if(n==0){codec.queueInputBuffer(i,0,0,pos*1000000/48000,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputEnd=true;}else{mix.block(pos,n,data,settings);for(int j=0;j<n*2;j++)b.putShort(data[j]);codec.queueInputBuffer(i,0,n*4,pos*1000000/48000,0);pos+=n;progress.update((settings.master?33:0)+(int)(pos*(settings.master?67:100)/Math.max(1,mix.frames)));}last=System.nanoTime();}}
     int o=codec.dequeueOutputBuffer(info,10000);if(o==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){track=mux.addTrack(codec.getOutputFormat());mux.start();started=true;}else if(o>=0){if(info.size>0&&(info.flags&MediaCodec.BUFFER_FLAG_CODEC_CONFIG)==0){if(!started)throw new IOException("Ошибка AAC");ByteBuffer b=codec.getOutputBuffer(o);b.position(info.offset);b.limit(info.offset+info.size);mux.writeSampleData(track,b,info);}outputEnd=(info.flags&MediaCodec.BUFFER_FLAG_END_OF_STREAM)!=0;codec.releaseOutputBuffer(o,false);last=System.nanoTime();}if(System.nanoTime()-last>15000000000L)throw new IOException("Кодировщик не отвечает");
    }
   }finally{codec.release();if(mux!=null){try{if(started)mux.stop();}finally{mux.release();}}}
  }
 }
}
