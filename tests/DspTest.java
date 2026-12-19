package tj.vocalstudio;
import java.io.*;
public final class DspTest {
 public static void main(String[] args)throws Exception{
  if(Dsp.shiftFrames(-500)!=-24000||Dsp.shiftFrames(10)!=480)throw new AssertionError("shift");
  Dsp.Settings s=new Dsp.Settings();s.music=100;s.voice=0;float[] p=new float[2];Dsp d=new Dsp();d.frame(.2f,-.3f,0,s,p);if(Math.abs(p[0]-.2f)>.0001||Math.abs(p[1]+.3f)>.0001)throw new AssertionError("stereo");
  s.voice=150;s.music=150;for(int i=0;i<48000;i++){d.frame(1,1,1,s,p);if(Math.abs(p[0])>.971||Math.abs(p[1])>.971)throw new AssertionError("limiter");}
  ByteArrayOutputStream out=new ByteArrayOutputStream();Pcm.wavHeader(out,192000);if(out.size()!=44||!new String(out.toByteArray(),0,4).equals("RIFF"))throw new AssertionError("wav");
  File m=File.createTempFile("music-test",".pcm"),v=File.createTempFile("voice-test",".pcm");try{try(OutputStream o=new FileOutputStream(m)){for(int i=0;i<2000;i++){Pcm.put(o,(short)0);Pcm.put(o,(short)0);}}try(OutputStream o=new FileOutputStream(v)){for(int i=0;i<2000;i++)Pcm.put(o,(short)(i==0?12000:0));}s.music=0;s.voice=100;s.compressor=false;s.shift=10;short[] b=new short[1000];try(Pcm.Mix mix=new Pcm.Mix(m,v,0)){mix.block(0,500,b,s);for(int i=0;i<960;i++)if(b[i]!=0)throw new AssertionError("early voice");if(b[960]==0)throw new AssertionError("missing shifted voice");}}finally{m.delete();v.delete();}
  System.out.println("PASS: shift, stereo, limiter, WAV header, shifted mix");
 }
}
