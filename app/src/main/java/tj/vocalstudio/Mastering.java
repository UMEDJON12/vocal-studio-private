package tj.vocalstudio;

/** 48 kHz K-weighted integrated loudness estimate and short look-ahead stereo limiter. */
final class Mastering {
    static final int BLOCK=240;
    // Extra margin for reconstruction and lossy codecs; AAC can still overshoot.
    static final float CEILING=(float)Math.pow(10,-1.3/20);
    static final class Meter {
        final Dsp.Biquad[] shelf={new Dsp.Biquad(),new Dsp.Biquad()},hp={new Dsp.Biquad(),new Dsp.Biquad()};
        final double[] ring=new double[19200],energy=new double[1201]; final long[] count=new long[1201];
        int index,filled,hop; double sum;
        Meter(){for(int i=0;i<2;i++){shelf[i].set(1.53512485958697,-2.69169618940638,1.19839281085285,1,-1.69065929318241,.73248077421585);hp[i].set(1,-2,1,1,-1.99004745483398,.99007225036621);}}
        void add(float l,float r){double a=hp[0].next(shelf[0].next(l)),b=hp[1].next(shelf[1].next(r)),e=a*a+b*b;sum+=e-ring[index];ring[index]=e;if(++index==ring.length)index=0;if(filled<ring.length)filled++;if(++hop>=4800){hop=0;if(filled==ring.length)bin(sum/ring.length);}}
        void bin(double e){double lu=-.691+10*Math.log10(Math.max(1e-15,e));if(lu< -70)return;int i=(int)Math.max(0,Math.min(1200,Math.round((lu+100)*10)));count[i]++;energy[i]+=e;}
        double loudness(){if(filled<ring.length&&filled>0)bin(sum/filled);double total=0;long n=0;for(int i=0;i<count.length;i++){total+=energy[i];n+=count[i];}if(n==0)return Double.NEGATIVE_INFINITY;double gate=-.691+10*Math.log10(total/n)-10;total=0;n=0;for(int i=0;i<count.length;i++)if(i/10.0-100>=Math.max(-70,gate)){total+=energy[i];n+=count[i];}return n==0?Double.NEGATIVE_INFINITY:-.691+10*Math.log10(total/n);}
        float gain(){double lu=loudness();return Double.isFinite(lu)?Dsp.clamp((float)Math.pow(10,(-13.5-lu)/20),.125f,4f):1f;}
    }
    // Four-phase, 12-tap windowed-sinc interpolator. The peak estimate includes adjacent blocks.
    static final float[][] FIR=new float[3][12];static{for(int p=0;p<3;p++){double sum=0;for(int j=0;j<12;j++){double x=j-5-(p+1)/4.0;double v=Math.sin(Math.PI*x)/(Math.PI*x)*(.5+.5*Math.cos(Math.PI*x/6));FIR[p][j]=(float)v;sum+=v;}for(int j=0;j<12;j++)FIR[p][j]/=sum;}}
    static float peak(float[] a,float[] b,float[] c){float peak=0;for(int i=-6;i<BLOCK+6;i++)for(int ch=0;ch<2;ch++){peak=Math.max(peak,Math.abs(sample(a,b,c,i,ch)));for(float[] w:FIR){float v=0;for(int j=0;j<12;j++)v+=w[j]*sample(a,b,c,i+j-5,ch);peak=Math.max(peak,Math.abs(v));}}return peak;}
    static float sample(float[] a,float[] b,float[] c,int i,int ch){return i<0?a[(BLOCK+i)*2+ch]:i>=BLOCK?c[(i-BLOCK)*2+ch]:b[i*2+ch];}
    private float envelope=1;private final float[] zero=new float[BLOCK*2];
    void apply(float[] previous,float[] current,float[] next,float gain,float[] out){float pk=peak(previous,current,next)*gain;float target=Math.min(1,CEILING/Math.max(.00001f,pk));float future=Math.min(1,CEILING/Math.max(.00001f,peak(current,next,zero)*gain));if(target<envelope)envelope=target;for(int i=0;i<BLOCK;i++){float desired=Math.min(target,future);envelope=desired<envelope?envelope+(desired-envelope)/(BLOCK-i):envelope+(desired-envelope)*.0003f;float g=gain*envelope;out[i*2]=current[i*2]*g;out[i*2+1]=current[i*2+1]*g;}}
}
