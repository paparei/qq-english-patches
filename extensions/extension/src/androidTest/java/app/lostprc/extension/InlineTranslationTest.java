package app.lostprc.extension;

import android.content.Context;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class InlineTranslationTest extends InstrumentationTestCase {
    public void testOldCallbacksCannotPaintReusedView() throws Throwable {
        runTestOnUiThread(() -> {
            Context ctx = getInstrumentation().getTargetContext();
            LinearLayout host = new LinearLayout(ctx);
            host.setId(0x7f0a187f);
            host.setOrientation(LinearLayout.VERTICAL);
            View bubble = new View(ctx) {
                @Override public boolean isAttachedToWindow() { return true; }
            };
            host.addView(bubble);
            InlineTranslation first = InlineTranslation.capture(null, bubble, 21);
            long old = first.begin();
            first.clear(); // component bind, same physical row and even the same message ID
            InlineTranslation rebound = InlineTranslation.capture(null, bubble, 21);
            long superseded = rebound.begin();
            long latest = rebound.begin();
            rebound.finish(latest, "current");
            first.finish(old, "previous binding");
            rebound.finish(superseded, "previous request");
            TextView label = (TextView) host.getChildAt(1);
            assertEquals("current\nTap to dismiss", label.getText().toString());
            assertTrue(label.performClick());
            rebound.finish(latest, "after dismissal");
            assertEquals(1, host.getChildCount());
            assertSame(bubble, host.getChildAt(0));
        });
    }
}
