package tj.vocalstudio;
import java.io.*;import java.nio.file.*;import java.util.*;
public final class TakeTest {
 static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
 static File tone(File dir,String name,int frames,int sample)throws Exception{File f=new File(dir,name);try(OutputStream o=new BufferedOutputStream(new FileOutputStream(f))){for(int i=0;i<frames;i++)Pcm.put(o,(short)sample);}return f;}
 static short at(File f,long n)throws Exception{try(RandomAccessFile r=new RandomAccessFile(f,"r")){r.seek(n*2);return Short.reverseBytes(r.readShort());}}
 static double rms(File f,boolean auto,boolean comp,int percent)throws Exception{Pcm.VocalProfile p=Pcm.profile(f);Dsp d=new Dsp(p.gain,p.rms);Dsp.Settings s=new Dsp.Settings();s.music=0;s.voice=percent;s.autoGain=auto;s.compressor=comp;float[] pair=new float[2];double power=0;long n=f.length()/2;try(Pcm.Reader r=new Pcm.Reader(f,1)){for(int i=0;i<n;i++){d.frame(0,0,r.sample(i,0),s,pair);check(Float.isFinite(pair[0])&&Math.abs(pair[0])<=.971f,"safe peak");if(i>=4800)power+=pair[0]*pair[0];}}return Math.sqrt(power/(n-4800));}
 public static void main(String[] args)throws Exception{
  File dir=Files.createTempDirectory("takes").toFile();try{
   File first=tone(dir,"first.pcm",96000,10000);byte[] original=Files.readAllBytes(first.toPath());Take old=new Take(first,0,"bluetooth",-200);
   long punch=old.end(-200,500000);check(punch==86400,"aligned end");
   File capture=tone(dir,"capture.pcm",144000,-10000),joined=new File(dir,"joined.pcm");
   // Same route, capture starts 1 s before the raw punch; pre-roll must not extend the take.
   Take second=Take.merge(old,capture,48000,punch,-200,-200,500000,joined);
   check(second.file.length()/2==192000,"append length and pre-roll trim");check(at(joined,94799)==10000,"old prefix unchanged");check(Math.abs(at(joined,95999)-at(joined,96000))<30,"smooth append boundary");check(at(joined,110000)==-10000,"new audio at expected timeline");check(Arrays.equals(original,Files.readAllBytes(first.toPath())),"backup immutable");
   // Route change: wired current shift -20 ms, global Bluetooth reference -200 ms.
   File thirdCapture=tone(dir,"third-capture.pcm",144000,5000),thirdFile=new File(dir,"third.pcm");long cut=70000;
   Take third=Take.merge(second,thirdCapture,24000,cut,-20,-200,500000,thirdFile);
   long raw=Take.rawPunch(cut,-200);check(raw==79600,"punch coordinate");check(Take.rawOrigin(24000,-20,-200)==32640,"route shift translation");
   check(at(thirdFile,raw-1)==at(joined,raw-1),"overwrite preserves prefix");check(at(thirdFile,raw)==at(joined,raw),"overwrite fades in after punch");check(at(thirdFile,raw+1200)==5000,"overwrite replaced suffix");check(third.file.length()/2==176640,"overwrite truncates previous suffix");
   ArrayDeque<Take> undo=new ArrayDeque<>();undo.push(old);undo.push(second);check(undo.pop().file.equals(joined)&&undo.pop().file.equals(first),"undo restores snapshots LIFO");check(Arrays.equals(original,Files.readAllBytes(first.toPath())),"first still exact after multiple takes");
   try{Take.merge(old,tone(dir,"empty.pcm",10,500),0,punch,-200,-200,500000,new File(dir,"invalid.pcm"));throw new AssertionError("accepted empty take");}catch(IOException expected){}
   check(Take.played(480000,900000,924000)==504000,"head not reset by flush");check(Take.played(480000,0,24000)==504000,"head reset by flush");check(Take.played(100,900,800)==100,"negative delta clamped");check(Take.played(100,0xfffffff0L,16)==132,"unsigned wrap");
   System.out.println("PASS: append, 25 ms crossfade, overwrite, different route shift, multiple undo, invalid take and playback-head baseline/wrap");
   for(int amp:new int[]{300,900,3500,15000,28000}){File f=new File(dir,"sine-"+amp+".pcm");try(OutputStream o=new BufferedOutputStream(new FileOutputStream(f))){for(int i=0;i<96000;i++)Pcm.put(o,(short)(amp*Math.sin(2*Math.PI*440*i/48000)));}
    double off=rms(f,false,false,100),on=rms(f,true,false,100),compressed=rms(f,true,true,100),dryComp=rms(f,false,true,100);check(compressed>=on*.99,"compressor loses normalized RMS at "+amp+": "+compressed+" vs "+on);check(dryComp>=off*.99,"compressor loses dry RMS at "+amp);if(amp<=3500)check(on>off*1.5,"quiet voice not amplified");rms(f,true,true,300);System.out.printf(Locale.ROOT,"PASS: amplitude %d, auto gain %.2fx, compressor RMS ratio %.3f (auto), %.3f (manual)%n",amp,Pcm.normalization(f),compressed/on,dryComp/off);}
   check(Pcm.normalization(tone(dir,"silence.pcm",96000,0))==1f,"silence no boost");check(new Dsp.Settings().music==70&&new Dsp.Settings().autoGain,"defaults");for(float v=-5;v<=5;v+=.01f)check(Math.abs(Dsp.vocalLimit(v))<=.901f,"vocal limiter");
   System.out.println("PASS: bounded auto gain, makeup, silence, 300% and vocal soft limiter");
  }finally{for(File f:dir.listFiles())f.delete();dir.delete();}
 }
}
