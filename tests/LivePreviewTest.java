package tj.vocalstudio;
import java.io.*;import java.util.*;import java.util.concurrent.atomic.AtomicReference;

/** Host regression: the same live path used by StudioService, with no Android audio device. */
public final class LivePreviewTest {
 static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
 static final int N=480;
 static void generate(File m,File v,int frames,boolean constant)throws Exception{
  try(OutputStream a=new BufferedOutputStream(new FileOutputStream(m));OutputStream b=new BufferedOutputStream(new FileOutputStream(v))){
   for(int i=0;i<frames;i++){double x=constant?.75:.17*Math.sin(i*.063)+.13*Math.sin(i*.17), y=constant?.75:.13*Math.sin(i*.059)+.08*Math.sin(i*.117), q=constant?.4:.12*Math.sin(i*.047)+.07*Math.sin(i*.89);
    Pcm.put(a,Dsp.pcm((float)x));Pcm.put(a,Dsp.pcm((float)y));Pcm.put(b,Dsp.pcm((float)q));}
  }
 }
 static double rms(short[] b){double sum=0;for(short x:b)sum+=(double)x*x;return Math.sqrt(sum/b.length);}
 static void mainSequence(File m,File v)throws Exception{
  Dsp.Settings s=new Dsp.Settings().preset(4);short[] a=new short[N*2],b=a.clone();
  try(Pcm.Mix live=new Pcm.Mix(m,v,0);Pcm.Mix ref=new Pcm.Mix(m,v,0)){
   for(int i=0;i<40;i++){live.liveBlock(i*N,N,a,s);ref.block(i*N,N,b,s);check(Arrays.equals(a,b),"dry timeline " + i);}
   Dsp.Settings master=s.copy();master.master=true;
   for(int i=40;i<80;i++){live.liveBlock(i*N,N,a,master);ref.block(i*N,N,b,s);}
   for(int i=80;i<120;i++){live.liveBlock(i*N,N,a,s);ref.block(i*N,N,b,s);if(i>=84)check(Arrays.equals(a,b),"master switch shifted timeline "+i);}
   long seek=12345;live.reset();live.liveBlock(seek,N,a,s);ref.reset();ref.block(seek,N,b,s);check(Arrays.equals(a,b),"seek mismatch");
  }
  System.out.println("PASS: dry samples identical; master off/on/off preserves absolute timeline; seek resets only explicitly");
 }
 static void transition(File m,File v)throws Exception{
  Dsp.Settings s=new Dsp.Settings().preset(4);s.voice=100;s.music=100;short[] buf=new short[N*2];int maxJump=0,prev=0;double settledOff=0,settledOn=0;
  try(Pcm.Mix mix=new Pcm.Mix(m,v,0)){
   for(int i=0;i<160;i++){Dsp.Settings n=s.copy();n.master=i>=40&&i<100;if(i>=120)n.voice=0;mix.liveBlock(i*N,N,buf,n);
    for(int j=0;j<buf.length;j+=2){if(i>5)maxJump=Math.max(maxJump,Math.abs(buf[j]-prev));prev=buf[j];}
    if(i==35)settledOff=rms(buf);if(i==90){settledOn=rms(buf);for(short x:buf)check(Math.abs((int)x)<=Math.ceil(Mastering.CEILING*32768)+1,"master ceiling");}
   }
  }
  check(maxJump<400,"switch discontinuity "+maxJump);check(settledOn<settledOff,"master not applied");System.out.printf(Locale.ROOT,"PASS: DC transition max adjacent step %d PCM, master ceiling and smooth gain/voice switches%n",maxJump);
 }
 static void concurrent(File m,File v)throws Exception{
  AtomicReference<Dsp.Settings> shared=new AtomicReference<>(new Dsp.Settings().preset(0));short[] a=new short[N*2];Set<Integer> fingerprints=new HashSet<>();
  Thread ui=new Thread(()->{for(int i=0;i<2500;i++){Dsp.Settings x=shared.get().preset(i%5);x.shift=(i%3-1)*1000;x.voice=i%301;x.music=i%151;x.master=(i&1)==0;x.warmth=i%101-50;x.air=50-i%101;x.noiseOn=(i%3==0);x.noise=i%101;x.ess=i%101;x.duck=i%101;x.reverb=i%101;x.preDelay=i%46;x.echo=i%101;shared.set(x);if(i%8==0)try{Thread.sleep(1);}catch(InterruptedException e){return;}}});
  long begin=System.nanoTime();ui.start();try(Pcm.Mix mix=new Pcm.Mix(m,v,0)){for(int i=0;i<400;i++){Dsp.Settings n=shared.get();mix.liveBlock(i*N,N,a,n);fingerprints.add(Arrays.hashCode(a));for(short x:a)check(Math.abs((int)x)<32768,"clipped");}}finally{ui.join();}
  check(fingerprints.size()>200,"output stalled");System.out.printf(Locale.ROOT,"PASS: concurrent copy-on-write presets and all parameters, ±1000 ms shifts, 4 seconds of streamed PCM in %.3f s (host JVM, includes thread join)%n",(System.nanoTime()-begin)/1e9);
 }
 public static void main(String[] args)throws Exception{
  File dir=java.nio.file.Files.createTempDirectory("vocal-live").toFile(),m=new File(dir,"music.pcm"),v=new File(dir,"voice.pcm"),cm=new File(dir,"constant-m.pcm"),cv=new File(dir,"constant-v.pcm");
  try{generate(m,v,48000*6,false);generate(cm,cv,48000*2,true);mainSequence(m,v);transition(cm,cv);concurrent(m,v);}finally{for(File f:dir.listFiles())f.delete();dir.delete();}
 }
}
