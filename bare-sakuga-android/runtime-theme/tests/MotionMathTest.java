package dev.baresakuga.nativechrome;

public final class MotionMathTest {
    static int count;
    static void ok(boolean check,String message) {
        count++;
        if(!check)throw new AssertionError(message);
    }
    public static void main(String[] args) {
        for(int n=0;n<8;n++){
            boolean old=(n&4)!=0, now=(n&2)!=0, notify=(n&1)!=0;
            ok(MotionMath.accepted(old,now,notify)==(n==3),"refresh transition "+n);
        }
        ok(MotionMath.progress(40,80)==.5f,"half pull");
        ok(MotionMath.progress(100,80)==1,"clamped overscroll");
        ok(MotionMath.progress(-1,80)==0,"negative pull");
        ok(MotionMath.progress(Float.NaN,80)==0,"NaN motion");
        ok(MotionMath.progress(20,0)==0,"invalid threshold");
        ok(MotionMath.progress(20,Float.POSITIVE_INFINITY)==0,"invalid infinity");
        ok(MotionMath.waist(20,1)<MotionMath.waist(20,0),"neck pinches continuously");
        ok(MotionMath.waist(20,1)>0,"neck remains continuous until accepted release");
        ok(MotionMath.active(0,520)&&MotionMath.active(519,520),"bounded active animation");
        ok(!MotionMath.active(-1,520)&&!MotionMath.active(520,520),"no idle frame request");
        for(int slot=-1;slot<=5;slot++)ok(MotionMath.slot(slot)==(slot==0||slot==1||slot==3),"configurable slot "+slot);
        ok(MotionMath.distinctSwap(0,3,4,7),"valid source/target");
        ok(!MotionMath.distinctSwap(0,0,4,7),"same slot rejected");
        ok(!MotionMath.distinctSwap(0,4,4,7),"fixed menu rejected");
        ok(!MotionMath.distinctSwap(1,3,7,7),"duplicate action rejected");
        ok(!MotionMath.distinctSwap(1,3,0,7),"invalid action rejected");
        System.out.println("PASS: "+count+" native refresh/reorder contract checks");
    }
}
