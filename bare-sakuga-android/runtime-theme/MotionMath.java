package dev.baresakuga.nativechrome;

/** Small pure-Java contract shared by the Android renderers and CI tests. */
final class MotionMath {
    private MotionMath() {}
    static boolean accepted(boolean wasRefreshing, boolean refreshing, boolean notify) {
        return !wasRefreshing && refreshing && notify;
    }
    static float progress(float motion, float threshold) {
        if (Float.isNaN(motion) || Float.isInfinite(motion) ||
                Float.isNaN(threshold) || Float.isInfinite(threshold) || threshold <= 0) return 0;
        return Math.max(0,Math.min(1,motion/threshold));
    }
    static float waist(float radius,float progress) {
        return radius*(.76f-.51f*(float)Math.pow(Math.max(0,Math.min(1,progress)),1.18));
    }
    static boolean active(long elapsed,long duration) {
        return elapsed>=0 && elapsed<duration;
    }
    static boolean slot(int value) { return value==0 || value==1 || value==3; }
    static boolean distinctSwap(int from,int to,int a,int b) {
        return slot(from)&&slot(to)&&from!=to&&a>0&&b>0&&a!=b;
    }
}
