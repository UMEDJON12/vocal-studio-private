package tj.vocalstudio;
import java.io.*;

final class Pcm {
    static final int RATE=Dsp.RATE;
    static void put(OutputStream o,short x)throws IOException{o.write(x&255);o.write((x>>8)&255);}
    static void intLE(OutputStream o,long x)throws IOException{for(int i=0;i<4;i++)o.write((int)(x>>(i*8))&255);}
    static void wavHeader(OutputStream o,long bytes)throws IOException{
        if(bytes>0xffffffffL-36)throw new IOException("Размер WAV превышает 4 ГБ");
        o.write(new byte[]{'R','I','F','F'});intLE(o,bytes+36);o.write(new byte[]{'W','A','V','E','f','m','t',' '});intLE(o,16);put(o,(short)1);put(o,(short)2);intLE(o,RATE);intLE(o,RATE*4);put(o,(short)4);put(o,(short)16);o.write(new byte[]{'d','a','t','a'});intLE(o,bytes);
    }
    static final class Reader implements Closeable{
        final RandomAccessFile file; final int channels; final long frames; final byte[] cache=new byte[65536]; long base=-1; int valid;
        Reader(File f,int channels)throws IOException{file=new RandomAccessFile(f,"r");this.channels=channels;frames=file.length()/(2*channels);}
        float sample(long frame,int channel)throws IOException{if(frame<0||frame>=frames)return 0;long pos=(frame*channels+channel)*2;if(base<0||pos<base||pos+1>=base+valid){base=pos/32768*32768;file.seek(base);valid=(int)Math.min(cache.length,file.length()-base);file.readFully(cache,0,valid);}int i=(int)(pos-base);return (short)((cache[i]&255)|(cache[i+1]<<8))/32768f;}
        public void close()throws IOException{file.close();}
    }
    interface Progress { void update(int percent); }
    static void resample(File src,File dst,int rate)throws IOException{resample(src,dst,rate,x->{});}
    static void resample(File src,File dst,int rate,Progress progress)throws IOException{
        if(rate<=0)throw new IOException("Некорректная частота");
        if(rate==RATE){try(InputStream in=new FileInputStream(src);OutputStream out=new FileOutputStream(dst)){byte[] b=new byte[65536];int n;long done=0;while((n=in.read(b))!=-1){out.write(b,0,n);done+=n;progress.update((int)(done*100/Math.max(1,src.length())));}}return;}
        try(RandomAccessFile r=new RandomAccessFile(src,"r");OutputStream out=new BufferedOutputStream(new FileOutputStream(dst),65536)){
            long frames=r.length()/4,total=Math.round(frames*(double)RATE/rate);double cutoff=Math.min(1.0,(double)RATE/rate)*0.94;
            float[][] weights=new float[1024][32];for(int p=0;p<1024;p++){double sum=0;for(int j=0;j<32;j++){double x=j-15-p/1024.0;double z=Math.PI*x*cutoff;double w=(Math.abs(z)<1e-10?cutoff:Math.sin(z)/(Math.PI*x))*(0.5+0.5*Math.cos(Math.PI*x/16));weights[p][j]=(float)w;sum+=w;}for(int j=0;j<32;j++)weights[p][j]/=sum;}
            final int block=4096;int capacity=(int)Math.ceil(block*(double)rate/RATE)+36;byte[] bytes=new byte[capacity*4],output=new byte[block*4];float[] left=new float[capacity],right=new float[capacity];
            for(long start=0;start<total;start+=block){int n=(int)Math.min(block,total-start);long first=start*rate/RATE-15,last=(start+n-1)*rate/RATE+16;int len=(int)(last-first+1);java.util.Arrays.fill(left,0,len,0);java.util.Arrays.fill(right,0,len,0);long lo=Math.max(0,first),hi=Math.min(frames,last+1);int offset=(int)(lo-first),read=(int)Math.max(0,hi-lo);r.seek(lo*4);r.readFully(bytes,0,read*4);for(int k=0;k<read;k++){int j=k*4;left[offset+k]=(short)((bytes[j]&255)|(bytes[j+1]<<8))/32768f;right[offset+k]=(short)((bytes[j+2]&255)|(bytes[j+3]<<8))/32768f;}
                for(int k=0;k<n;k++){long numerator=(start+k)*rate;int base=(int)(numerator/RATE-15-first),phase=(int)((numerator%RATE)*1024/RATE);float l=0,rr=0;float[] w=weights[phase];for(int j=0;j<32;j++){l+=left[base+j]*w[j];rr+=right[base+j]*w[j];}short a=Dsp.pcm(l),b=Dsp.pcm(rr);int z=k*4;output[z]=(byte)a;output[z+1]=(byte)(a>>8);output[z+2]=(byte)b;output[z+3]=(byte)(b>>8);}out.write(output,0,n*4);progress.update((int)((start+n)*100/Math.max(1,total)));}
        }
    }
    /** Robust level estimate from active 20 ms windows; ignores silence and isolated peaks.
     * Target RMS -17 dBFS, max boost 12x, capped by the 99.5th percentile of active samples. */
    static final class VocalProfile{final float gain,rms;VocalProfile(float g,float r){gain=g;rms=r;}}
    static float normalization(File file)throws IOException{return profile(file).gain;}
    // Takes are immutable after commit. Bounded cache also covers recent undo operations.
    private static final java.util.LinkedHashMap<String,VocalProfile> profiles=new java.util.LinkedHashMap<String,VocalProfile>(32,.75f,true){protected boolean removeEldestEntry(java.util.Map.Entry<String,VocalProfile> e){return size()>32;}};
    static VocalProfile profile(File file)throws IOException{
        if(file==null)return new VocalProfile(1f,0f);
        String key=file.getAbsolutePath()+":"+file.length()+":"+file.lastModified();
        synchronized(profiles){VocalProfile cached=profiles.get(key);if(cached!=null)return cached;}
        VocalProfile value=measureProfile(file);synchronized(profiles){profiles.put(key,value);}return value;
    }
    private static VocalProfile measureProfile(File file)throws IOException{
        int[] levels=new int[1001],peaks=new int[1001];long active=0,samples=0;
        byte[] b=new byte[1920];try(InputStream in=new BufferedInputStream(new FileInputStream(file),65536)){
            int n;while((n=readBlock(in,b))>0){if(n<2)break;double power=0;int count=n/2;
                for(int i=0;i<count;i++){float v=(short)((b[2*i]&255)|(b[2*i+1]<<8))/32768f;power+=v*v;}
                double rms=Math.sqrt(power/count);if(rms<0.002)continue;
                levels[Math.min(1000,(int)Math.round(rms*1000))]++;active++;
                for(int i=0;i<count;i++){int v=(short)((b[2*i]&255)|(b[2*i+1]<<8));peaks[Math.min(1000,Math.round(Math.abs(v)/32.768f))]++;samples++;}
            }
        }
        if(active==0)return new VocalProfile(1f,0f);
        float rms=percentile(levels,active,0.75),peak=percentile(peaks,samples,0.995);
        return new VocalProfile(Dsp.clamp(Math.min(0.1413f/Math.max(.001f,rms),0.72f/Math.max(.001f,peak)),1f,12f),rms);
    }
    private static int readBlock(InputStream in,byte[] b)throws IOException{int pos=0;while(pos<b.length){int n=in.read(b,pos,b.length-pos);if(n<0)break;pos+=n;}return pos;}
    private static float percentile(int[] h,long n,double p){long sum=0,target=(long)Math.ceil(n*p);for(int i=0;i<h.length;i++){sum+=h[i];if(sum>=target)return i/1000f;}return 1;}
    static final class Mix implements Closeable{
        final Reader music,voice; final File voiceFile; private Reader voiceAlt; final long frames,origin; final VocalProfile profile; Dsp dsp; final float[] pair=new float[2];
        Mix(File m,File v,long origin)throws IOException{this(m,v,origin,0);}
        Mix(File m,File v,long origin,int shift)throws IOException{voiceFile=v;profile=Pcm.profile(v);music=new Reader(m,2);try{voice=v==null?null:new Reader(v,1);}catch(IOException e){music.close();throw e;}this.origin=origin;dsp=new Dsp(profile.gain,profile.rms);frames=voice==null?music.frames:Math.min(music.frames,Math.max(0,origin+voice.frames+Dsp.shiftFrames(shift))+RATE);}
        private float masterGain=1; private Mastering mastering=new Mastering();private long masterCursor=-1;private int masterOffset=Mastering.BLOCK;private float[] past=new float[Mastering.BLOCK*2],current=past.clone(),ahead=past.clone(),output=past.clone();
        private void raw(long f,Dsp.Settings s,float[] dest)throws IOException{long shift=Dsp.shiftFrames(s.shift);float v=voice==null?0:voice.sample(f-origin-shift,0);dsp.rawFrame(music.sample(f,0),music.sample(f,1),v,s,dest);}
        void prepareMaster(Dsp.Settings s,Progress progress,java.util.function.BooleanSupplier cancelled)throws IOException{if(!s.master||voice==null)return;Mastering.Meter meter=new Mastering.Meter();reset();for(long f=0;f<frames;f++){raw(f,s,pair);meter.add(pair[0],pair[1]);if((f&8191)==0){if(cancelled.getAsBoolean())throw new IOException("Предпрослушивание отменено");progress.update((int)(f*100/Math.max(1,frames)));}}masterGain=meter.gain();reset();progress.update(100);}
        void reset(){live=null;dsp=new Dsp(profile.gain,profile.rms);mastering=new Mastering();masterCursor=-1;masterOffset=Mastering.BLOCK;java.util.Arrays.fill(past,0);java.util.Arrays.fill(current,0);java.util.Arrays.fill(ahead,0);}
        private void fill(long start,float[] b,Dsp.Settings s)throws IOException{for(int i=0;i<Mastering.BLOCK;i++){if(start+i<frames){raw(start+i,s,pair);b[i*2]=pair[0];b[i*2+1]=pair[1];}else b[i*2]=b[i*2+1]=0;}}
        private void initMaster(long start,Dsp.Settings s)throws IOException{reset();long warm=Math.max(0,start-2L*RATE);for(long i=warm;i<start;i++)raw(i,s,pair);fill(start,current,s);fill(start+Mastering.BLOCK,ahead,s);masterCursor=start;masterOffset=Mastering.BLOCK;}
        void block(long start,int count,short[] data,Dsp.Settings s)throws IOException{if(s.master&&voice!=null){if(masterCursor!=start)initMaster(start,s);for(int i=0;i<count;i++){if(masterOffset==Mastering.BLOCK){mastering.apply(past,current,ahead,masterGain,output);float[] tmp=past;past=current;current=ahead;ahead=tmp;fill(masterCursor+2L*Mastering.BLOCK,ahead,s);masterOffset=0;}data[i*2]=Dsp.pcm(output[masterOffset*2]);data[i*2+1]=Dsp.pcm(output[masterOffset*2+1]);masterOffset++;masterCursor++;}}else{for(int i=0;i<count;i++){raw(start+i,s,pair);dsp.protect(pair);data[i*2]=Dsp.pcm(pair[0]);data[i*2+1]=Dsp.pcm(pair[1]);}}}
        // Preview has a permanent lookahead pipeline. Switching master never changes its timeline.
        // All mutable state below belongs exclusively to the audio worker.
        private Live live;
        void liveBlock(long start,int count,short[] data,Dsp.Settings s)throws IOException{
            if(voiceFile!=null&&voiceAlt==null)voiceAlt=new Reader(voiceFile,1);
            if(live==null||live.cursor!=start)live=new Live(start,s);
            live.render(count,data,s);
        }
        private final class Live {
            private static final int FADE=960; // 20 ms
            private final Mastering limit=new Mastering();
            private final Dsp bypass=new Dsp();
            private Dsp active=new Dsp(profile.gain,profile.rms),next=new Dsp(profile.gain,profile.rms);
            private Dsp.Settings applied,target;private int fade;
            private Reader activeVoice=voice,nextVoice=voiceAlt;
            private final float[] oldPair=new float[2],newPair=new float[2];
            private float[] prev=new float[Mastering.BLOCK*2],cur=prev.clone(),future=prev.clone(),masterOut=prev.clone(),dry=prev.clone();
            private final float[] bypassPair=new float[2];private float masterBlend;
            private long cursor,rawCursor;private int offset=Mastering.BLOCK;
            Live(long start,Dsp.Settings s)throws IOException{
                cursor=start;applied=s;masterBlend=s.master?1:0;
                // At a seek, warm only 250 ms (no song-wide analysis or blocking master pass).
                for(long f=Math.max(0,start-RATE/4);f<start;f++)renderRaw(f,s,oldPair);
                rawCursor=start;fillLive(cur,s);fillLive(future,s);
            }
            private void renderRaw(long f,Dsp.Settings s,float[] dest)throws IOException{
                if(fade==0&&s!=applied){active.copyStateTo(next);target=s;fade=FADE;}
                float l=music.sample(f,0),r=music.sample(f,1);
                active.rawFrame(l,r,activeVoice==null?0:activeVoice.sample(f-origin-Dsp.shiftFrames(applied.shift),0),applied,dest);
                if(fade>0){next.rawFrame(l,r,nextVoice==null?0:nextVoice.sample(f-origin-Dsp.shiftFrames(target.shift),0),target,newPair);
                    float t=(FADE-fade+1)/(float)FADE;dest[0]+=(newPair[0]-dest[0])*t;dest[1]+=(newPair[1]-dest[1])*t;
                    if(--fade==0){Dsp tmp=active;active=next;next=tmp;Reader rr=activeVoice;activeVoice=nextVoice;nextVoice=rr;applied=target;}}
            }
            private void fillLive(float[] buffer,Dsp.Settings s)throws IOException{
                for(int i=0;i<Mastering.BLOCK;i++,rawCursor++){
                    if(rawCursor<music.frames){renderRaw(rawCursor,s,oldPair);buffer[i*2]=oldPair[0];buffer[i*2+1]=oldPair[1];}
                    else buffer[i*2]=buffer[i*2+1]=0;
                }
            }
            void render(int count,short[] data,Dsp.Settings s)throws IOException{
                float desired=s.master&&voice!=null?1:0;
                for(int i=0;i<count;i++,cursor++){
                    if(offset==Mastering.BLOCK){
                        // Both paths use the very same samples, with no offset on bypass.
                        limit.apply(prev,cur,future,1f,masterOut);
                        for(int j=0;j<Mastering.BLOCK;j++){bypassPair[0]=cur[2*j];bypassPair[1]=cur[2*j+1];bypass.protect(bypassPair);dry[2*j]=bypassPair[0];dry[2*j+1]=bypassPair[1];}
                        float[] tmp=prev;prev=cur;cur=future;future=tmp;fillLive(future,s);offset=0;
                    }
                    masterBlend+=Dsp.clamp(desired-masterBlend,-1f/FADE,1f/FADE);
                    int j=offset++*2;data[i*2]=Dsp.pcm(dry[j]+(masterOut[j]-dry[j])*masterBlend);data[i*2+1]=Dsp.pcm(dry[j+1]+(masterOut[j+1]-dry[j+1])*masterBlend);
                }
            }
        }
        public void close()throws IOException{try{music.close();}finally{try{if(voice!=null)voice.close();}finally{if(voiceAlt!=null)voiceAlt.close();}}}
    }
}
