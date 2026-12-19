package tj.vocalstudio;
import java.util.Arrays;
/** Normalized matched filter, median of three independent acoustic measurements. */
final class Calibration {
 static final int RATE=48000, SPACING=72000, LENGTH=1440, COUNT=3, MAX=48000;
 static short[] pulse(){short[] a=new short[LENGTH];double phase=0;for(int i=0;i<a.length;i++){double t=i/(double)a.length;phase+=2*Math.PI*(1200+3800*t)/RATE;a[i]=(short)(10500*Math.sin(phase)*Math.pow(Math.sin(Math.PI*t),2));}return a;}
 static int measure(short[] samples,int reference){short[] p=pulse();int[] offsets=new int[COUNT];int count=0;double pe=0;for(short x:p)pe+=(double)x*x;for(int k=0;k<COUNT;k++){int start=reference+k*SPACING;int best=-1;double score=0;for(int i=Math.max(0,start);i<=Math.min(start+MAX,samples.length-p.length);i+=4){double sum=0,energy=0;for(int j=0;j<p.length;j+=8){double x=samples[i+j];sum+=x*p[j];energy+=x*x;}double corr=Math.abs(sum)/Math.sqrt(Math.max(1,energy*pe/8));if(corr>score&&energy/(p.length/8)>10000){score=corr;best=i;}}if(best>=0&&score>=0.48){int fine=best;double top=0;for(int i=Math.max(start,best-8);i<=Math.min(samples.length-p.length,best+8);i++){double sum=0,e=0;for(int j=0;j<p.length;j++){double x=samples[i+j];sum+=x*p[j];e+=x*x;}double c=Math.abs(sum)/Math.sqrt(Math.max(1,e*pe));if(c>top){top=c;fine=i;}}if(top>=0.48)offsets[count++]=fine-start;}}
 if(count<2)throw new IllegalArgumentException("Тестовый сигнал слишком тихий или зашумлён. Поднесите наушник ближе и повторите.");Arrays.sort(offsets,0,count);int median=offsets[count/2],sum=0,n=0;for(int i=0;i<count;i++)if(Math.abs(offsets[i]-median)<=RATE*35/1000){sum+=offsets[i];n++;}if(n<2)throw new IllegalArgumentException("Замеры нестабильны. Повторите калибровку.");return Math.round(sum/(float)n*1000/RATE);}
}
