// SPDX-License-Identifier: EPL-2.0
package io.huly.android;

import android.os.Bundle;
import androidx.fragment.app.FragmentActivity;

/** Platform lifecycle entry point. Screen state belongs to the Compose root. */
public final class MainActivity extends FragmentActivity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        HulyRootKt.bindHuly(this);
    }
}
