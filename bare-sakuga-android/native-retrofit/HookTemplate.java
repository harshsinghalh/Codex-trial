package dev.baresakuga.nativechrome;

import android.content.Context;
import android.util.AttributeSet;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.widget.FrameLayout;

/** Build-time template only: its three methods are grafted into the two pinned
 * FrameLayout subclasses. This class is never packaged or instantiated. */
public final class HookTemplate extends FrameLayout {
    public HookTemplate(Context c, AttributeSet a) { super(c,a); }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        boolean handled=super.dispatchTouchEvent(e);
        ChromeMotion.touch(this,e,handled);
        return handled;
    }
    @Override protected void dispatchDraw(Canvas c) {
        int save=ChromeMotion.before(this,c);
        try { super.dispatchDraw(c); } finally { c.restoreToCount(save); }
        ChromeMotion.after(this,c);
    }
    @Override protected void onDetachedFromWindow() {
        ChromeMotion.detach(this);
        super.onDetachedFromWindow();
    }
}
