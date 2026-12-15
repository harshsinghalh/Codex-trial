package dev.baresakuga.nativechrome;
import android.app.Activity;
import android.os.Bundle;
import android.widget.FrameLayout;

public final class ProbeActivity extends Activity {
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(new FrameLayout(this));
    }
}
