package tj.vocalstudio;

/** Shared deterministic processing for preview and export. */
public final class Dsp {
    public static final int RATE=48000;
    public static final String[] PRESETS={"Чистая студия","Поп / Эстрада","Тёплый лирический","Концертный зал","Без обработки"};
    public static final class Settings {
        public int music=70, voice=100, shift=0, noise=35, reverb=18;
        public boolean noiseOn=false, reverbOn=false, compressor=true, autoGain=true;
        public boolean eq=false,deEss=false,pocket=false,delay=false,master=false;
        public int warmth=0,air=0,ess=35,duck=30,echo=12,preDelay=30,preset=-1;
        public Settings copy(){Settings s=new Settings();s.music=music;s.voice=voice;s.shift=shift;s.noise=noise;s.reverb=reverb;s.noiseOn=noiseOn;s.reverbOn=reverbOn;s.compressor=compressor;s.autoGain=autoGain;s.eq=eq;s.deEss=deEss;s.pocket=pocket;s.delay=delay;s.master=master;s.warmth=warmth;s.air=air;s.ess=ess;s.duck=duck;s.echo=echo;s.preDelay=preDelay;s.preset=preset;return s;}
        public Settings preset(int p){Settings s=copy();s.preset=p;s.noiseOn=false;s.noise=35;s.eq=s.deEss=s.pocket=s.compressor=s.autoGain=s.reverbOn=s.master=p!=4;s.delay=p>=1&&p<=3;
            int[][] values={{10,15,35,30,0,20,30},{0,35,55,55,20,25,25},{30,-5,30,35,15,40,40},{5,10,40,40,25,70,35},{0,0,0,0,0,0,30}};
            int[] v=values[p];s.warmth=v[0];s.air=v[1];s.ess=v[2];s.duck=v[3];s.echo=v[4];s.reverb=v[5];s.preDelay=v[6];return s;}
    }
    /** RBJ biquads in transposed direct form II; coefficients calculated only on settings changes. */
    static final class Biquad {
        double b0=1,b1,b2,a1,a2,z1,z2;
        void set(double b0,double b1,double b2,double a0,double a1,double a2){this.b0=b0/a0;this.b1=b1/a0;this.b2=b2/a0;this.a1=a1/a0;this.a2=a2/a0;}
        float next(float x){double y=b0*x+z1;z1=b1*x-a1*y+z2;z2=b2*x-a2*y;return (float)y;}
        void hp(double f,double q){double w=2*Math.PI*f/RATE,c=Math.cos(w),a=Math.sin(w)/(2*q);set((1+c)/2,-1-c,(1+c)/2,1+a,-2*c,1-a);}
        void peak(double f,double q,double db){double w=2*Math.PI*f/RATE,c=Math.cos(w),a=Math.sin(w)/(2*q),A=Math.pow(10,db/40);set(1+a*A,-2*c,1-a*A,1+a/A,-2*c,1-a/A);}
        void band(double f,double q){double w=2*Math.PI*f/RATE,c=Math.cos(w),a=Math.sin(w)/(2*q);set(a,0,-a,1+a,-2*c,1-a);}
        void shelf(double f,double db){double w=2*Math.PI*f/RATE,c=Math.cos(w),A=Math.pow(10,db/40),t=Math.sin(w)*Math.sqrt(2*A);set(A*((A+1)+(A-1)*c+t),-2*A*((A-1)+(A+1)*c),A*((A+1)+(A-1)*c-t),(A+1)-(A-1)*c+t,2*((A-1)-(A+1)*c),(A+1)-(A-1)*c-t);}
    }
    private final Biquad highpass=new Biquad(),box=new Biquad(),warm=new Biquad(),presence=new Biquad(),airFilter=new Biquad(),sibilance=new Biquad();
    private Settings configured; private float essEnv,essFull,essGain,duckEnv,duckGain=1;
    private final float[] pre=new float[2400],echoL=new float[7200],echoR=new float[10080];private int preIndex,el,er;private float lowL,lowR;
    private void configure(Settings s){if(configured==s)return;configured=s;highpass.hp(80,.707);box.peak(310,1.1,-2.2);warm.peak(180,.8,s.warmth*.08);presence.peak(3200,.85,1.2+s.air*.055);airFilter.shelf(8500,s.air*.075);sibilance.band(6800,1.7);}
    private static final class Comb {final float[] buf;int i;float low;Comb(int n){buf=new float[n];}float next(float x){float y=buf[i];low+=0.32f*(y-low);buf[i]=x+0.72f*low;if(++i==buf.length)i=0;return y;}}
    private static final class AllPass {final float[] buf;int i;AllPass(int n){buf=new float[n];}float next(float x){float d=buf[i],y=d-0.5f*x;buf[i]=x+0.5f*y;if(++i==buf.length)i=0;return y;}}
    private final Comb[] left={new Comb(1213),new Comb(1399),new Comb(1559),new Comb(1777)},right={new Comb(1237),new Comb(1423),new Comb(1583),new Comb(1801)};
    private final AllPass[] al={new AllPass(241),new AllPass(367)},ar={new AllPass(263),new AllPass(389)};
    private float wet(Comb[] bank,AllPass[] ap,float x){float y=0;for(Comb c:bank)y+=c.next(x)*0.25f;for(AllPass a:ap)y=a.next(y);return y;}
    private final float normalization,referenceRms;
    public Dsp(){this(1f,0.18f);}
    public Dsp(float gain){this(gain,0.18f);}
    public Dsp(float gain,float rms){normalization=gain;referenceRms=rms;}
    /** Soft-knee 2.5:1, with compensation bounded to preserve peak headroom. */
    static float reductionDb(float envelope){float db=20f*(float)Math.log10(Math.max(1e-6f,envelope));float over=db+15f;return over<=-4?0:over>=4?0.6f*over:0.6f*(over+4)*(over+4)/16f;}
    static float compressorGain(float envelope,float reference){float makeup=Math.min(12f,Math.max(4f,reductionDb(reference)+2f));return (float)Math.pow(10,(makeup-reductionDb(envelope))/20f);}
    static float vocalLimit(float x){float a=Math.abs(x);return a<=0.55f?x:Math.copySign(0.55f+0.35f*(float)Math.tanh((a-0.55f)/0.35f),x);}
    private float envelope, gate=1, comp=1, limiter=1, compTarget=1;private int compTick;
    public static float clamp(float x,float lo,float hi){return Math.max(lo,Math.min(hi,x));}
    public static short pcm(float f){return (short)Math.round(clamp(f,-1f,32767f/32768f)*32768f);}
    public static long shiftFrames(int millis){return Math.round(millis*RATE/1000.0);}
    public void frame(float l,float r,float vocal,Settings s,float[] out){rawFrame(l,r,vocal,s,out);protect(out);}
    void protect(float[] out){float peak=Math.max(Math.abs(out[0]),Math.abs(out[1]));float lim=peak>0.97f?0.97f/peak:1f;limiter=lim<limiter?lim:limiter+(lim-limiter)*0.004f;out[0]*=limiter;out[1]*=limiter;}
    /** Copy audio-thread-owned state into a reusable second branch for a short crossfade.
     * Settings objects are published as immutable snapshots by the caller. */
    void copyStateTo(Dsp d){
        d.configured=configured;d.essEnv=essEnv;d.essFull=essFull;d.essGain=essGain;d.duckEnv=duckEnv;d.duckGain=duckGain;
        d.preIndex=preIndex;d.el=el;d.er=er;d.lowL=lowL;d.lowR=lowR;
        System.arraycopy(pre,0,d.pre,0,pre.length);System.arraycopy(echoL,0,d.echoL,0,echoL.length);System.arraycopy(echoR,0,d.echoR,0,echoR.length);
        copyFilter(highpass,d.highpass);copyFilter(box,d.box);copyFilter(warm,d.warm);copyFilter(presence,d.presence);copyFilter(airFilter,d.airFilter);copyFilter(sibilance,d.sibilance);
        copyCombs(left,d.left);copyCombs(right,d.right);copyAllPass(al,d.al);copyAllPass(ar,d.ar);
        d.envelope=envelope;d.gate=gate;d.comp=comp;d.limiter=limiter;d.compTarget=compTarget;d.compTick=compTick;
    }
    private static void copyFilter(Biquad a,Biquad b){b.b0=a.b0;b.b1=a.b1;b.b2=a.b2;b.a1=a.a1;b.a2=a.a2;b.z1=a.z1;b.z2=a.z2;}
    private static void copyCombs(Comb[] a,Comb[] b){for(int i=0;i<a.length;i++){b[i].i=a[i].i;b[i].low=a[i].low;System.arraycopy(a[i].buf,0,b[i].buf,0,a[i].buf.length);}}
    private static void copyAllPass(AllPass[] a,AllPass[] b){for(int i=0;i<a.length;i++){b[i].i=a[i].i;System.arraycopy(a[i].buf,0,b[i].buf,0,a[i].buf.length);}}
    /** Unmastered floating point mix, shared by measurement and actual rendering. */
    void rawFrame(float l,float r,float vocal,Settings s,float[] out){
        configure(s);float v=vocal;
        if(s.eq)v=airFilter.next(presence.next(warm.next(box.next(highpass.next(v)))));
        float abs=Math.abs(v); envelope+=(abs-envelope)*(abs>envelope?0.01f:0.001f);
        float threshold=0.002f+s.noise*0.00022f;
        float target=s.noiseOn?clamp(envelope/threshold,0.12f,1f):1f;
        gate+=(target-gate)*(target>gate?0.015f:0.0004f); if(s.noiseOn)v*=gate;
        v*=s.autoGain?normalization:1f;
        if(s.deEss){float band=sibilance.next(v);float a=Math.abs(band),full=Math.abs(v);essEnv+=(a-essEnv)*(a>essEnv?.035f:.0015f);essFull+=(full-essFull)*(full>essFull?.035f:.0015f);float want=clamp((essEnv-.012f)/.08f,0,1)*clamp((essEnv/(essFull+.001f)-.32f)/.45f,0,1)*s.ess*.0075f;essGain+=(want-essGain)*(want>essGain?.025f:.002f);v-=band*essGain;}
        if((compTick++&15)==0)compTarget=s.compressor?compressorGain(envelope*(s.autoGain?normalization:1f),referenceRms*(s.autoGain?normalization:1f)):1f;
        comp+=(compTarget-comp)*(compTarget<comp?0.006f:0.001f);v*=s.compressor?comp:1f;
        float dry=v*s.voice/100f;float activity=Math.abs(dry);duckEnv+=(activity-duckEnv)*(activity>duckEnv?.001f:.00013f);
        float duckTarget=s.pocket?1f-(1f-.66834f)*s.duck/100f*clamp((duckEnv-.008f)/.045f,0,1):1f;
        duckGain+=(duckTarget-duckGain)*(duckTarget<duckGain?.0008f:.00012f);
        float dl=0,dr=0;if(s.reverbOn){int n=Math.max(0,Math.min(pre.length-1,s.preDelay*48));float delayed=n==0?v:pre[(preIndex+pre.length-n)%pre.length];pre[preIndex]=v;if(++preIndex==pre.length)preIndex=0;float amount=s.reverb/100f*.65f;dl=wet(left,al,delayed)*amount;dr=wet(right,ar,delayed)*amount;}
        if(s.delay){float a=echoL[el],b=echoR[er];lowL+=.26f*(a-lowL);lowR+=.26f*(b-lowR);echoL[el]=v+.26f*lowR;echoR[er]=v+.26f*lowL;if(++el==echoL.length)el=0;if(++er==echoR.length)er=0;dl+=lowL*s.echo*.0035f;dr+=lowR*s.echo*.0035f;}
        float vl=vocalLimit(dry+dl*s.voice/100f),vr=vocalLimit(dry+dr*s.voice/100f);
        float mg=s.music/100f*(s.pocket?duckGain:1f);out[0]=l*mg+vl;out[1]=r*mg+vr;
    }
}
