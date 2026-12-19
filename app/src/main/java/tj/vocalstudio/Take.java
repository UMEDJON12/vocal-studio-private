package tj.vocalstudio;
import java.io.*;

/** Immutable take snapshots; positions are in 48 kHz frames, not milliseconds. */
final class Take {
    static final int FADE=1200; // 25 ms
    final File file; final long origin; final String route; final int shift;
    Take(File f,long o,String r,int s){file=f;origin=o;route=r;shift=s;}
    long end(int globalShift,long duration){return Math.max(0,Math.min(duration,origin+file.length()/2+Dsp.shiftFrames(globalShift)));}
    // Translate a capture on the current output route into the existing raw timeline.
    static long rawOrigin(long captureOrigin,int currentShift,int globalShift){return captureOrigin+Dsp.shiftFrames(currentShift)-Dsp.shiftFrames(globalShift);}
    static long rawPunch(long punch,int globalShift){return punch-Dsp.shiftFrames(globalShift);}
    /** Old file is never modified. Preserve prefix, replace suffix, smooth first 25 ms.
     *  Appends use captured overlap before the boundary when available; otherwise a
     *  short fade out/in. Pre-roll is never appended as a second verse. */
    static Take merge(Take old, File capture,long captureOrigin,long punch,int currentShift,int globalShift,long duration,File dest)throws IOException{
        long cut=rawPunch(punch,globalShift), fresh=rawOrigin(captureOrigin,currentShift,globalShift);
        long newEnd=Math.min(capture.length()/2+fresh,duration-Dsp.shiftFrames(globalShift));
        if(newEnd<=cut||newEnd<=fresh)throw new IOException("Новый фрагмент не записан");
        long start=Math.min(old.origin,cut),oldEnd=old.origin+old.file.length()/2;
        boolean append=cut>=oldEnd;
        try(Pcm.Reader a=new Pcm.Reader(old.file,1);Pcm.Reader b=new Pcm.Reader(capture,1);OutputStream out=new BufferedOutputStream(new FileOutputStream(dest),65536)){
            for(long f=start;f<newEnd;f++){
                float x=a.sample(f-old.origin,0), y=b.sample(f-fresh,0),v;
                if(f<cut){v=x;if(append&&f>=cut-FADE){float t=(f-(cut-FADE))/(float)FADE; // only append: short edge overlap
                    // Use the recorded lead-in only if it exists; otherwise taper to zero.
                    v=x*(1-t)+(f>=fresh?y:0)*t;
                }}else if(!append&&f<cut+FADE){float t=(f-cut)/(float)FADE;v=x*(1-t)+y*t;}
                else if(fresh>=cut&&f>=fresh&&f<fresh+FADE){v=y*(f-fresh)/(float)FADE;}else v=y;
                Pcm.put(out,Dsp.pcm(v));
            }
        }
        return new Take(dest,start,old.route,globalShift);
    }
    static long played(long anchor,long base,long now){
        long delta=now-base;
        // Unsigned playback-head wrap (roughly every 24.9 hours at 48 kHz).
        if(delta<0&&base>0xf0000000L&&now<0x10000000L)delta+=0x100000000L;
        return anchor+Math.max(0,delta);
    }
}
